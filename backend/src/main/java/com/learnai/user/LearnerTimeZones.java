package com.learnai.user;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.Duration;
import java.time.ZoneId;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * Fuseau horaire de chaque apprenant (story #94) : il définit son « jour » (échéances des flashcards à minuit,
 * répétitions du jour, plafond de nouvelles cartes par jour). Le navigateur envoie son fuseau IANA dans l'en-tête
 * {@link #HEADER} ; il est retenu dans {@code users.timeZone} à la première révision ({@link #remember}) pour le
 * tableau de bord. Sans fuseau connu : {@code app.flashcards.day-zone} ({@code FLASHCARDS_DAY_ZONE}, UTC).
 * Story #99 : l'en-tête n'est pas cru sur parole ; un CHANGEMENT de fuseau n'entre en vigueur qu'au début du jour
 * suivant de l'ancien fuseau ({@link #decide}) : changer de fuseau n'avance jamais le jour ni le plafond.
 */
@Component
public class LearnerTimeZones {

    /** En-tête HTTP portant le fuseau IANA du navigateur (ex. {@code Europe/Paris}). */
    public static final String HEADER = "X-Time-Zone";

    private static final String FIELD = "timeZone";
    private static final String SINCE = "timeZoneSince";
    private static final String PENDING = "pendingTimeZone";
    private static final String PENDING_AT = "pendingTimeZoneAt";

    /** Nombre maximal d'apprenants gardés dans le cache de {@link #cachedZone} (au-delà, il est vidé). */
    static final int MAX_CACHED_USERS = 10_000;

    private final MongoTemplate mongo;
    private final ZoneId defaultZone;
    private final Clock clock;
    private final Duration cacheTtl;
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();

    private record Cached(State state, Instant loadedAt) {
    }

    /** Sans cache ({@link #cachedZone} lit à chaque appel). */
    public LearnerTimeZones(MongoTemplate mongo, String defaultZone, Clock clock) {
        this(mongo, defaultZone, clock, Duration.ZERO);
    }

    /**
     * @param cacheTtl story #113 : durée pendant laquelle {@link #cachedZone} réutilise l'état lu
     *                 ({@code TIME_ZONE_CACHE_TTL}, PT5M ; PT0S = pas de cache)
     */
    @Autowired
    public LearnerTimeZones(MongoTemplate mongo, @Value("${app.flashcards.day-zone:UTC}") String defaultZone,
                            Clock clock, @Value("${app.time-zones.cache-ttl:PT5M}") Duration cacheTtl) {
        this.mongo = mongo;
        this.defaultZone = ZoneId.of(defaultZone);
        this.clock = clock;
        if (cacheTtl == null || cacheTtl.isNegative()) {
            throw new IllegalArgumentException("app.time-zones.cache-ttl must be zero or positive");
        }
        this.cacheTtl = cacheTtl;
    }

    public ZoneId defaultZone() {
        return defaultZone;
    }

    /**
     * Fuseau IANA d'un en-tête ; vide si absent ou blanc.
     *
     * @throws InvalidTimeZoneException identifiant inconnu ou décalage fixe (seules les régions IANA sont admises)
     */
    public static Optional<ZoneId> parse(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        String id = value.trim();
        if (id.length() > 64 || !ZoneId.getAvailableZoneIds().contains(id)) {
            throw new InvalidTimeZoneException();
        }
        try {
            return Optional.of(ZoneId.of(id));
        } catch (DateTimeException e) {
            throw new InvalidTimeZoneException();
        }
    }

    /** Fuseau effectif de l'apprenant (sans en-tête), 1 lecture par projection. */
    public ZoneId zoneOf(String userId) {
        return zone(userId).zone();
    }

    /**
     * Story #113 : fuseau effectif pour JOURNALISER une action (jour d'apprentissage), sans lecture si l'état de
     * l'apprenant a été lu il y a moins de {@code cacheTtl} par cette instance. Le fuseau effectif est recalculé à
     * chaque appel ({@link #effective}, pur) : un changement en attente entre en vigueur à l'heure exacte. Une
     * déclaration enregistrée par CETTE instance vide l'entrée ; une déclaration faite sur une autre instance est vue
     * au plus {@code cacheTtl} plus tard.
     */
    public LearnerZone cachedZone(String userId) {
        Instant now = clock.instant();
        if (cacheTtl.isZero()) {
            return effective(read(userId), now, defaultZone);
        }
        Cached cached = cache.get(userId);
        if (cached == null || !now.isBefore(cached.loadedAt().plus(cacheTtl))) {
            if (cache.size() >= MAX_CACHED_USERS) {
                cache.clear();
            }
            cached = new Cached(read(userId), now);
            cache.put(userId, cached);
        }
        return effective(cached.state(), now, defaultZone);
    }

    /** Oublie le cache de {@link #cachedZone} (tests qui écrivent directement en base). */
    public void clearCache() {
        cache.clear();
    }

    /** Fuseau effectif de l'apprenant et son entrée en vigueur (1 lecture par projection). */
    public LearnerZone zone(String userId) {
        return effective(read(userId), clock.instant(), defaultZone);
    }

    /**
     * Fuseau à utiliser pour une lecture (aucune écriture) : le fuseau effectif de l'apprenant ; l'en-tête n'est
     * pris tel quel que si aucun fuseau n'a encore été déclaré (première déclaration, comme {@link #remember}).
     *
     * @throws InvalidTimeZoneException en-tête invalide (400)
     */
    public LearnerZone resolve(String userId, String header) {
        Optional<ZoneId> requested = parse(header);
        return decide(read(userId), requested.orElse(null), clock.instant(), defaultZone).effective();
    }

    /**
     * Comme {@link #resolve}, puis enregistre la déclaration du navigateur : un fuseau DIFFÉRENT du fuseau effectif
     * n'est retenu qu'en attente ({@code pendingTimeZone}), en vigueur au prochain minuit du fuseau effectif
     * ({@code pendingTimeZoneAt}) ; revenir au fuseau effectif annule l'attente. Écriture conditionnelle (rien si
     * inchangé ; une écriture concurrente l'emporte).
     */
    public LearnerZone remember(String userId, String header) {
        Optional<ZoneId> requested = parse(header);
        State current = read(userId);
        Decision decision = decide(current, requested.orElse(null), clock.instant(), defaultZone);
        if (decision.next() != null && !decision.next().equals(current)) {
            write(userId, current, decision.next());
        }
        return decision.effective();
    }

    /**
     * Comme {@link #resolve}, avec le changement de fuseau EN ATTENTE (story #101, pour l'afficher à l'apprenant) :
     * celui déjà enregistré, ou celui que la déclaration {@code header} mettrait en attente à la prochaine révision.
     * Aucune écriture, 1 lecture.
     *
     * @throws InvalidTimeZoneException en-tête invalide (400)
     */
    public Status status(String userId, String header) {
        Optional<ZoneId> requested = parse(header);
        return status(read(userId), requested.orElse(null), clock.instant(), defaultZone);
    }

    /**
     * Fuseau effectif et changement en attente : {@code pending} = fuseau qui s'appliquera à {@code pendingFrom}
     * (minuit suivant du fuseau effectif), {@code null} si aucun changement n'attend.
     */
    public record Status(LearnerZone effective, ZoneId pending, Instant pendingFrom) {
    }

    /** État affiché (pur) : décision de {@link #decide} appliquée à l'état lu, sans rien écrire. */
    public static Status status(State s, ZoneId requested, Instant now, ZoneId defaultZone) {
        Decision decision = decide(s, requested, now, defaultZone);
        State after = decision.next() != null ? decision.next() : s;
        boolean waiting = known(after.pending()) && after.pendingAt() != null && now.isBefore(after.pendingAt());
        return new Status(decision.effective(), waiting ? ZoneId.of(after.pending()) : null,
                waiting ? after.pendingAt() : null);
    }

    /** Fuseaux enregistrés d'un apprenant ({@code users}). */
    public record State(String zone, Instant since, String pending, Instant pendingAt) {

        public static final State NONE = new State(null, null, null, null);
    }

    /** Fuseau effectif et, si une écriture est nécessaire, le nouvel état ({@code null} = rien à écrire). */
    public record Decision(LearnerZone effective, State next) {
    }

    /**
     * Fuseau effectif (pur) : le fuseau en attente dès son heure d'entrée en vigueur, sinon le fuseau retenu, sinon
     * le fuseau par défaut.
     */
    public static LearnerZone effective(State s, Instant now, ZoneId defaultZone) {
        if (known(s.pending()) && s.pendingAt() != null && !now.isBefore(s.pendingAt())) {
            return new LearnerZone(ZoneId.of(s.pending()), s.pendingAt());
        }
        if (known(s.zone())) {
            return new LearnerZone(ZoneId.of(s.zone()), s.since());
        }
        return LearnerZone.of(defaultZone);
    }

    /**
     * Règle de changement de fuseau (pure, story #99) : le fuseau déclaré par le navigateur n'est pas cru sur
     * parole pour le jour en cours. Première déclaration (aucun fuseau retenu ni en attente) : retenue tout de suite.
     * Fuseau différent du fuseau effectif : mis EN ATTENTE jusqu'au début du jour suivant du fuseau effectif ; le
     * nouveau jour commence alors à cet instant au plus tôt ({@link LearnerZone#dayStart}). Changer de fuseau ne
     * raccourcit donc jamais le jour en cours et ne rouvre pas le plafond de nouvelles cartes.
     */
    public static Decision decide(State s, ZoneId requested, Instant now, ZoneId defaultZone) {
        LearnerZone effective = effective(s, now, defaultZone);
        boolean promoted = known(s.pending()) && s.pendingAt() != null && !now.isBefore(s.pendingAt());
        State base = promoted ? new State(s.pending(), s.pendingAt(), null, null)
                : new State(known(s.zone()) ? s.zone() : null, s.since(), s.pending(), s.pendingAt());
        if (requested == null) {
            return new Decision(effective, promoted ? base : null);
        }
        String id = requested.getId();
        if (base.zone() == null && base.pending() == null) {
            LearnerZone first = LearnerZone.of(requested);
            return new Decision(first, new State(id, null, null, null));
        }
        if (id.equals(effective.zone().getId())) {
            State next = base.pending() == null ? base : new State(base.zone(), base.since(), null, null);
            return new Decision(effective, next.equals(s) ? null : next);
        }
        State next = new State(base.zone() == null ? effective.zone().getId() : base.zone(), base.since(), id,
                effective.nextDayStart(now));
        if (id.equals(base.pending()) && base.pendingAt() != null) {
            next = base; // déjà en attente : l'heure d'entrée en vigueur ne recule ni n'avance
        }
        return new Decision(effective, next.equals(s) ? null : next);
    }

    private static boolean known(String zone) {
        return zone != null && ZoneId.getAvailableZoneIds().contains(zone);
    }

    /** État du fuseau lu sur le compte (pur). */
    public static State stateOf(User user) {
        return user == null ? State.NONE
                : new State(user.getTimeZone(), user.getTimeZoneSince(), user.getPendingTimeZone(),
                        user.getPendingTimeZoneAt());
    }

    /** Fuseau effectif du compte déjà lu (aucune lecture ; story #117 : dates des emails). */
    public ZoneId zoneOfAccount(User user) {
        return effective(stateOf(user), clock.instant(), defaultZone).zone();
    }

    private State read(String userId) {
        Query query = Query.query(Criteria.where("_id").is(userId));
        query.fields().include(FIELD, SINCE, PENDING, PENDING_AT);
        User user = mongo.findOne(query, User.class);
        return user == null ? State.NONE
                : new State(user.getTimeZone(), user.getTimeZoneSince(), user.getPendingTimeZone(),
                        user.getPendingTimeZoneAt());
    }

    /** Écriture conditionnée par l'état lu (une écriture concurrente n'est pas écrasée). */
    private void write(String userId, State read, State next) {
        Criteria unchanged = Criteria.where("_id").is(userId).and(FIELD).is(read.zone()).and(PENDING)
                .is(read.pending()).and(PENDING_AT).is(read.pendingAt());
        Update update = new Update();
        setOrUnset(update, FIELD, next.zone());
        setOrUnset(update, SINCE, next.since());
        setOrUnset(update, PENDING, next.pending());
        setOrUnset(update, PENDING_AT, next.pendingAt());
        // Story #146 : l'heure locale du rappel change avec le fuseau => échéance recalculée au prochain passage.
        update.unset(User.REVIEW_REMINDER_NEXT_AT);
        mongo.updateFirst(Query.query(unchanged), update, User.class);
        cache.remove(userId);
    }

    private static void setOrUnset(Update update, String field, Object value) {
        if (value == null) {
            update.unset(field);
        } else {
            update.set(field, value);
        }
    }
}
