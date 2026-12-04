package com.learnai.auth;

import com.learnai.mail.MailQueue;
import com.mongodb.client.model.CountOptions;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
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
 * Coût : un comptage borné à {@code max} sur l'index {@code ix_users_email_verified}.
 */
@Component
public class PendingAccountLimit {

    public static final String METRIC = "learnai.registration.paused";
    public static final String ALERT_REASON = "signups-paused";

    private static final Logger LOG = LoggerFactory.getLogger(PendingAccountLimit.class);

    private final MongoTemplate mongo;
    private final MailQueue mail;
    private final long max;
    private final Duration retryAfter;
    private final Counter paused;

    public PendingAccountLimit(MongoTemplate mongo, MailQueue mail, ObjectProvider<MeterRegistry> meters,
                               @Value("${app.verification.unverified-max:1000}") long max,
                               @Value("${app.verification.purge-interval:PT1H}") Duration retryAfter) {
        if (max < 0) {
            throw new IllegalStateException("UNVERIFIED_ACCOUNTS_MAX must be >= 0 (0 = no limit).");
        }
        this.mongo = mongo;
        this.mail = mail;
        this.max = max;
        this.retryAfter = retryAfter;
        this.paused = Counter.builder(METRIC).description("Sign-ups refused: too many accounts awaiting confirmation")
                .register(meters.getIfAvailable(SimpleMeterRegistry::new));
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
        paused.increment();
        LOG.warn("Sign-ups paused: {} accounts await email confirmation (UNVERIFIED_ACCOUNTS_MAX).", pending);
        mail.alertOperator(ALERT_REASON, """
                New sign-ups are paused: %d accounts await email confirmation (UNVERIFIED_ACCOUNTS_MAX). This usually \
                means a sign-up flood from many addresses. Sign-ups resume as accounts are confirmed or purged \
                (UNVERIFIED_ACCOUNT_RETENTION). The metric %s counts the refused sign-ups; further alerts of this \
                kind are grouped.
                """.formatted(pending, METRIC));
        throw new SignupsPausedException(retryAfter);
    }

    public long max() {
        return max;
    }
}
