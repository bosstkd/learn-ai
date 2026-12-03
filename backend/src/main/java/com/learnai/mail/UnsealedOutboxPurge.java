package com.learnai.mail;

import com.mongodb.client.model.Filters;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

/**
 * Remplace la migration retirée {@code 006-email-outbox-sealed-links} SANS dépendre de son inscription au journal
 * de chaque environnement : au démarrage, supprime les emails en attente dont le lien est encore en clair
 * ({@code link}, format antérieur au chiffrement {@link LinkSealer}). Ils ne sont de toute façon jamais envoyés
 * ({@link EmailOutbox} exige {@code sealedLink}) et expirent en au plus {@code EMAIL_VERIFICATION_TTL} : les
 * supprimer retire seulement un jeton en clair de la base ; l'utilisateur redemande un lien. Idempotent ; couvre
 * aussi la restauration d'une ancienne sauvegarde. Lecture : la file d'envoi est petite (TTL sur
 * {@code expiresAt}).
 */
@Component
@Order(4)
public class UnsealedOutboxPurge implements ApplicationRunner {

    public static final String REMOVED_MIGRATION = "006-email-outbox-sealed-links";

    private static final Logger LOG = LoggerFactory.getLogger(UnsealedOutboxPurge.class);

    private final MongoTemplate mongo;

    public UnsealedOutboxPurge(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public void run(ApplicationArguments args) {
        purge();
    }

    /** @return nombre d'emails supprimés */
    public long purge() {
        long deleted = mongo.getCollection(mongo.getCollectionName(OutboxEmail.class))
                .deleteMany(Filters.exists("link")).getDeletedCount();
        if (deleted > 0) {
            LOG.warn("{} pending email(s) with a link stored in clear text (format older than the link encryption) "
                    + "deleted: they were never sent; the users can ask for a new link.", deleted);
        }
        return deleted;
    }
}
