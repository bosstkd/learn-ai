package com.learnai.auth;

import com.learnai.mail.MailQueue;
import com.mongodb.client.model.CountOptions;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import com.learnai.user.User;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

/**
 * Plafond GLOBAL des comptes en attente de confirmation (story #96, dette « création de comptes par un attaquant très
 * équipé ») : avec beaucoup d'adresses IP et de calcul, un attaquant passe les limites par adresse et la preuve de
 * travail ; ce plafond borne ce qu'il peut créer quels que soient ses moyens : au-delà de
 * {@code UNVERIFIED_ACCOUNTS_MAX} comptes non confirmés (0 = sans plafond), toute nouvelle inscription reçoit 503
 * {@link SignupsPausedException} (+ {@code Retry-After}) — quel que soit l'email, donc sans révéler les comptes
 * existants — jusqu'à ce que la purge ({@link UnverifiedAccountPurge}) ou des confirmations libèrent de la place.
 * Les vrais visiteurs déjà inscrits ne sont pas touchés (confirmation, connexion, renvoi de lien). L'exploitant est
 * alerté (motif {@code signups-paused}, métrique {@link #METRIC}).
 * <p>
 * Story #104 (dette « inscriptions suspendues en cas d'attaque massive ») : plafond atteint, la place est d'abord
 * reprise au compte en attente le PLUS ANCIEN, s'il a plus de {@code UNVERIFIED_ACCOUNTS_EVICTION_MIN_AGE} (PT1H) :
 * suppression conditionnelle (toujours non confirmé, toujours aussi ancien) + emails en file annulés, puis
 * l'inscription continue. Les comptes d'une vague d'attaque, jamais confirmés, sont ainsi remplacés au fil des vraies
 * inscriptions au lieu de bloquer tout le monde jusqu'à la purge (7 jours). Le 503 ne reste que si TOUS les comptes en
 * attente ont moins de cet âge (vague plus rapide que {@code max} par {@code min-age}) ; son {@code Retry-After} est
 * alors l'instant où le plus ancien deviendra remplaçable (au plus {@code UNVERIFIED_ACCOUNT_PURGE_INTERVAL}). Un vrai
 * visiteur qui n'a pas confirmé dans ce délai pendant une attaque perd son compte en attente : il se réinscrit (même
 * réponse 201). Comptes confirmés et comptes antérieurs à la vérification ({@code emailVerified} absent) jamais
 * touchés. Alerte {@code pending-accounts-evicted}, métrique {@link #EVICTED_METRIC}.
 * <p>
 * Coût : un comptage borné à {@code max} sur l'index {@code ix_users_email_verified} ; plafond atteint seulement :
 * lecture triée des plus anciens (index {@code ix_users_pending_created}) + suppression.
 */
@Component
public class PendingAccountLimit {

    public static final String METRIC = "learnai.registration.paused";
    public static final String ALERT_REASON = "signups-paused";
    public static final String EVICTED_METRIC = "learnai.registration.evicted";
    public static final String EVICTED_ALERT_REASON = "pending-accounts-evicted";
    /** Candidats lus à la fois (une inscription concurrente peut avoir supprimé le premier). */
    static final int EVICTION_CANDIDATES = 3;

    private static final Logger LOG = LoggerFactory.getLogger(PendingAccountLimit.class);

    private final MongoTemplate mongo;
    private final MailQueue mail;
    private final long max;
    private final Duration retryAfter;
    private final Counter paused;
    private final Counter evicted;
    private final Clock clock;
    private final Duration evictionMinAge;

    public PendingAccountLimit(MongoTemplate mongo, MailQueue mail, ObjectProvider<MeterRegistry> meters, Clock clock,
                               @Value("${app.verification.unverified-max:1000}") long max,
                               @Value("${app.verification.purge-interval:PT1H}") Duration retryAfter,
                               @Value("${app.verification.unverified-eviction-min-age:PT1H}") Duration evictionMinAge,
                               @Value("${app.verification.unverified-retention:P7D}") Duration retention) {
        if (max < 0) {
            throw new IllegalStateException("UNVERIFIED_ACCOUNTS_MAX must be >= 0 (0 = no limit).");
        }
        if (evictionMinAge.isNegative() || evictionMinAge.compareTo(retention) > 0) {
            throw new IllegalStateException(
                    "UNVERIFIED_ACCOUNTS_EVICTION_MIN_AGE must be between 0 and UNVERIFIED_ACCOUNT_RETENTION.");
        }
        this.mongo = mongo;
        this.mail = mail;
        this.clock = clock;
        this.max = max;
        this.retryAfter = retryAfter;
        this.evictionMinAge = evictionMinAge;
        MeterRegistry registry = meters.getIfAvailable(SimpleMeterRegistry::new);
        this.paused = Counter.builder(METRIC).description("Sign-ups refused: too many accounts awaiting confirmation")
                .register(registry);
        this.evicted = Counter.builder(EVICTED_METRIC)
                .description("Oldest unconfirmed accounts removed to make room for a sign-up").register(registry);
    }

    /** Décision pure : inscriptions suspendues ? */
    static boolean full(long pending, long max) {
        return max > 0 && pending >= max;
    }

    /** @throws SignupsPausedException si le plafond est atteint */
    public void check() {
        if (max == 0) {
            return;
        }
        long pending = mongo.getCollection("users").countDocuments(new Document("emailVerified", false),
                new CountOptions().limit((int) Math.min(max, Integer.MAX_VALUE)));
        if (!full(pending, max)) {
            return;
        }
        Instant now = clock.instant();
        if (evictOldest(now)) {
            return;
        }
        paused.increment();
        LOG.warn("Sign-ups paused: {} accounts await email confirmation (UNVERIFIED_ACCOUNTS_MAX).", pending);
        mail.alertOperator(ALERT_REASON, """
                New sign-ups are paused: %d accounts await email confirmation (UNVERIFIED_ACCOUNTS_MAX). This usually \
                means a sign-up flood from many addresses faster than UNVERIFIED_ACCOUNTS_EVICTION_MIN_AGE: every \
                pending account is more recent. Sign-ups resume as soon as the oldest one can be replaced, or as \
                accounts are confirmed or purged. The metric %s counts the refused sign-ups; further alerts of this \
                kind are grouped.
                """.formatted(pending, METRIC));
        throw new SignupsPausedException(pausedFor(oldestPendingCreatedAt(), now, evictionMinAge, retryAfter));
    }

    /**
     * Décision pure : durée du 503 = instant où le plus ancien compte en attente deviendra remplaçable, bornée par
     * {@code ceiling} (intervalle de purge) et au moins 1 s ; {@code oldest} inconnu => {@code ceiling}.
     */
    static Duration pausedFor(Instant oldest, Instant now, Duration minAge, Duration ceiling) {
        if (oldest == null) {
            return ceiling;
        }
        Duration left = Duration.between(now, oldest.plus(minAge));
        if (left.compareTo(Duration.ofSeconds(1)) < 0) {
            return Duration.ofSeconds(1);
        }
        return left.compareTo(ceiling) > 0 ? ceiling : left;
    }

    /** Critère des comptes remplaçables : non confirmés et créés avant {@code cutoff}. */
    private static Criteria evictable(Instant cutoff) {
        return Criteria.where("emailVerified").is(false).and("createdAt").lte(cutoff);
    }

    /** Supprime le plus ancien compte en attente remplaçable ; vrai si une place a été libérée. */
    private boolean evictOldest(Instant now) {
        Instant cutoff = now.minus(evictionMinAge);
        Query oldest = Query.query(evictable(cutoff)).with(Sort.by(Sort.Direction.ASC, "createdAt"))
                .limit(EVICTION_CANDIDATES);
        oldest.fields().include("_id", "email");
        List<User> candidates = mongo.find(oldest, User.class);
        for (User user : candidates) {
            Query same = Query.query(Criteria.where("_id").is(user.getId())).addCriteria(evictable(cutoff));
            if (mongo.remove(same, User.class).getDeletedCount() > 0) {
                mail.cancel(user.getEmail());
                evicted.increment();
                LOG.warn("Too many accounts await email confirmation (UNVERIFIED_ACCOUNTS_MAX): the oldest one was "
                        + "removed to make room for a new sign-up.");
                mail.alertOperator(EVICTED_ALERT_REASON, """
                        %d accounts await email confirmation (UNVERIFIED_ACCOUNTS_MAX): to keep sign-ups open, the \
                        oldest unconfirmed accounts (older than UNVERIFIED_ACCOUNTS_EVICTION_MIN_AGE) are removed as \
                        new visitors sign up. This usually means a sign-up flood from many addresses. The metric %s \
                        counts the removed accounts; further alerts of this kind are grouped.
                        """.formatted(max, EVICTED_METRIC));
                return true;
            }
        }
        return false;
    }

    private Instant oldestPendingCreatedAt() {
        Query oldest = Query.query(Criteria.where("emailVerified").is(false))
                .with(Sort.by(Sort.Direction.ASC, "createdAt")).limit(1);
        oldest.fields().include("createdAt");
        User user = mongo.findOne(oldest, User.class);
        return user == null ? null : user.getCreatedAt();
    }

    public long max() {
        return max;
    }
}
