package com.learnai.activity;

import com.learnai.user.LearnerTimeZones;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Journal des jours d'apprentissage (story #29, collection {@code learning_days}, {@link LearningDay}) : appelé
 * après chaque action d'apprentissage réussie (section affichée, examen corrigé, flashcard révisée, question de
 * rappel répondue ou quiz passé). Jour = date civile dans le fuseau EFFECTIF de l'apprenant ; 1 upsert atomique.
 * Story #113 :
 * <ul>
 *   <li>le fuseau vient du cache de {@link LearnerTimeZones#cachedZone} (aucune lecture si l'apprenant a agi dans
 *   les {@code TIME_ZONE_CACHE_TTL} précédentes sur cette instance), ou de l'appelant qui le connaît déjà ;</li>
 *   <li>un échec (lecture du fuseau ou écriture) ne perd plus le jour : l'action est gardée en mémoire (au plus
 *   {@link #MAX_PENDING}) avec son heure, et réécrite par {@link #retryPending} ({@code LEARNING_DAYS_RETRY_INTERVAL})
 *   dans le jour où elle a eu lieu ; un arrêt brutal entre-temps est réparé au démarrage suivant par
 *   {@link LearningDaysStartupRepair} (reconstitution depuis les traces des actions).</li>
 * </ul>
 * L'action de l'apprenant n'est jamais interrompue.
 */
@Component
public class LearningActivity {

    private static final Logger log = LoggerFactory.getLogger(LearningActivity.class);

    /** Actions en attente de réécriture gardées au plus (au-delà : ERROR, réparées au prochain démarrage). */
    static final int MAX_PENDING = 10_000;

    /** Action dont le jour n'a pas pu être écrit ({@code zone} null = à relire). */
    record Pending(String userId, ActivityKind kind, ZoneId zone, Instant at) {
    }

    private final MongoTemplate mongo;
    private final LearnerTimeZones zones;
    private final Clock clock;
    private final Queue<Pending> pending = new ConcurrentLinkedQueue<>();
    private final AtomicInteger pendingCount = new AtomicInteger();

    public LearningActivity(MongoTemplate mongo, LearnerTimeZones zones, Clock clock) {
        this.mongo = mongo;
        this.zones = zones;
        this.clock = clock;
    }

    /** Action d'apprentissage maintenant, jour du fuseau effectif de l'apprenant (cache, story #113). */
    public void record(String userId, ActivityKind kind) {
        Instant now = clock.instant();
        ZoneId zone;
        try {
            zone = zones.cachedZone(userId).zone();
        } catch (RuntimeException e) {
            keep(new Pending(userId, kind, null, now), e);
            return;
        }
        write(new Pending(userId, kind, zone, now));
    }

    /** Action d'apprentissage maintenant, jour du fuseau {@code zone} (déjà connu de l'appelant). */
    public void record(String userId, ActivityKind kind, ZoneId zone) {
        write(new Pending(userId, kind, zone, clock.instant()));
    }

    private void write(Pending action) {
        try {
            upsertOnce(action);
        } catch (RuntimeException e) {
            keep(action, e);
        }
    }

    private void upsertOnce(Pending action) {
        ZoneId zone = action.zone() != null ? action.zone() : zones.zoneOf(action.userId());
        String day = LocalDate.ofInstant(action.at(), zone).toString();
        try {
            upsert(action.userId(), day, action.kind(), action.at(), 1);
        } catch (DuplicateKeyException e) {
            upsert(action.userId(), day, action.kind(), action.at(), 1); // insertion concurrente
        }
    }

    private void keep(Pending action, RuntimeException cause) {
        if (pendingCount.incrementAndGet() > MAX_PENDING) {
            pendingCount.decrementAndGet();
            log.error("Learning activity of {} not recorded (retry queue full, repaired at next start): {}",
                    action.userId(), cause.toString());
            return;
        }
        pending.add(action);
        log.warn("Learning activity of {} not recorded yet, will retry: {}", action.userId(), cause.toString());
    }

    /** Actions en attente de réécriture (tests, supervision). */
    public int pendingCount() {
        return pendingCount.get();
    }

    /**
     * Réécrit les actions dont le jour n'a pas pu être écrit, dans l'ordre ; s'arrête au premier échec (base encore
     * indisponible : l'action reste en tête de file).
     *
     * @return nombre d'actions écrites
     */
    @Scheduled(initialDelayString = "${app.activity.retry-interval:PT1M}",
            fixedDelayString = "${app.activity.retry-interval:PT1M}")
    public int retryPending() {
        int written = 0;
        Pending action;
        while ((action = pending.peek()) != null) {
            try {
                upsertOnce(action);
            } catch (RuntimeException e) {
                log.warn("Learning activity retry failed, {} pending: {}", pendingCount.get(), e.toString());
                break;
            }
            pending.poll();
            pendingCount.decrementAndGet();
            written++;
        }
        return written;
    }

    /**
     * Upsert du jour {@code day} : {@code events} augmenté de {@code increment}, {@code kind} ajouté,
     * {@code firstAt}/{@code lastAt} = min/max.
     */
    void upsert(String userId, String day, ActivityKind kind, Instant at, int increment) {
        Query query = Query.query(Criteria.where("_id").is(LearningDay.key(userId, day)));
        Update update = new Update()
                .setOnInsert("userId", userId)
                .setOnInsert("day", day)
                .inc("events", increment)
                .addToSet("kinds", kind)
                .min("firstAt", at)
                .max("lastAt", at);
        mongo.upsert(query, update, LearningDay.class);
    }

    /**
     * Story #32 : l'apprenant a-t-il fait l'une des actions {@code kinds} le jour {@code day} (jour civil de son
     * fuseau, comme à l'écriture) ? 1 lecture par clé.
     */
    public boolean didOn(String userId, LocalDate day, java.util.Collection<ActivityKind> kinds) {
        Query query = Query.query(Criteria.where("_id").is(LearningDay.key(userId, day.toString()))
                .and("kinds").in(kinds.stream().map(Enum::name).toList()));
        return mongo.exists(query, LearningDay.COLLECTION);
    }

    /** Jours qui comptent pour la série, du plus récent au plus ancien (story #62). */
    public List<LocalDate> activeDays(String userId) {
        return history(userId).days();
    }

    /**
     * Jours qui COMPTENT pour la série (story #62 : {@link LearningStreak#counts}, du plus récent au plus ancien) et
     * dernier jour RECONSTITUÉ ({@code rebuilt}, story #113 ; {@code null} si aucun) : 1 lecture indexée, projection
     * {@code day}/{@code kinds}/{@code rebuilt}.
     */
    public History history(String userId) {
        Query query = Query.query(Criteria.where("userId").is(userId)).with(Sort.by(Sort.Direction.DESC, "day"));
        query.fields().include("day", "kinds", "rebuilt");
        List<LocalDate> days = new ArrayList<>();
        LocalDate rebuiltUntil = null;
        for (Document d : mongo.find(query, Document.class, LearningDay.COLLECTION)) {
            if (!LearningStreak.counts(d.getList("kinds", String.class))) {
                continue; // story #62 : section seulement affichée, quiz passé
            }
            LocalDate day = LocalDate.parse(d.getString("day"));
            days.add(day);
            if (rebuiltUntil == null && Boolean.TRUE.equals(d.get("rebuilt"))) {
                rebuiltUntil = day;
            }
        }
        return new History(List.copyOf(days), rebuiltUntil);
    }

    /** Jours actifs et dernier jour reconstitué. */
    public record History(List<LocalDate> days, LocalDate rebuiltUntil) {
    }
}
