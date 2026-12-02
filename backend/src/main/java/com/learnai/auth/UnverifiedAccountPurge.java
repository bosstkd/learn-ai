package com.learnai.auth;

import com.learnai.mail.MailQueue;
import com.learnai.user.User;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Purge des comptes jamais confirmés : un compte inactif ({@code emailVerified=false}) créé depuis plus de
 * {@code UNVERIFIED_ACCOUNT_RETENTION} (P7D, au moins {@code EMAIL_VERIFICATION_TTL}) et dont le dernier lien a
 * expiré est supprimé (avec ses emails en file d'envoi) : l'adresse redevient libre. Toutes les
 * {@code UNVERIFIED_ACCOUNT_PURGE_INTERVAL} (PT1H). Un compte qui n'a jamais été confirmé n'a ni session, ni
 * progression, ni positionnement (connexion refusée). Les comptes antérieurs à la vérification d'email
 * ({@code emailVerified} absent) ne sont jamais concernés.
 * <p>
 * Suppression conditionnelle (mêmes critères, document par document) : plusieurs instances peuvent purger en même
 * temps ; un lien renvoyé entre la lecture et la suppression (nouvelle échéance) protège le compte.
 */
@Component
public class UnverifiedAccountPurge {

    private static final Logger LOG = LoggerFactory.getLogger(UnverifiedAccountPurge.class);

    private final MongoTemplate mongo;
    private final MailQueue mail;
    private final Clock clock;
    private final Duration retention;

    public UnverifiedAccountPurge(MongoTemplate mongo, MailQueue mail, Clock clock,
                                  @Value("${app.verification.unverified-retention:P7D}") Duration retention,
                                  @Value("${app.verification.token-ttl:P1D}") Duration tokenTtl) {
        if (retention.compareTo(tokenTtl) < 0) {
            throw new IllegalStateException(
                    "UNVERIFIED_ACCOUNT_RETENTION must be at least EMAIL_VERIFICATION_TTL (" + tokenTtl + ").");
        }
        this.mongo = mongo;
        this.mail = mail;
        this.clock = clock;
        this.retention = retention;
    }

    /** @return nombre de comptes supprimés */
    @Scheduled(initialDelayString = "${app.verification.purge-initial-delay:PT1M}",
            fixedDelayString = "${app.verification.purge-interval:PT1H}")
    public int purge() {
        Instant now = clock.instant();
        Criteria expired = Criteria.where("emailVerified").is(false)
                .and("createdAt").lte(now.minus(retention))
                .orOperator(Criteria.where("verificationExpiresAt").is(null), // absent compris
                        Criteria.where("verificationExpiresAt").lte(now));
        Query candidates = Query.query(expired);
        candidates.fields().include("_id", "email");
        List<User> accounts = mongo.find(candidates, User.class);
        int deleted = 0;
        for (User user : accounts) {
            Query same = Query.query(Criteria.where("_id").is(user.getId()))
                    .addCriteria(expired);
            if (mongo.remove(same, User.class).getDeletedCount() > 0) {
                mail.cancel(user.getEmail());
                deleted++;
            }
        }
        if (deleted > 0) {
            LOG.info("{} account(s) never confirmed within {} deleted.", deleted, retention);
        }
        return deleted;
    }
}
