package com.learnai.mail;

import com.learnai.migration.DataMigration;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.Updates;
import java.util.ArrayList;
import java.util.List;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

/**
 * Chiffre les liens encore en clair ({@code link}) des emails en attente écrits avant le chiffrement
 * ({@link LinkSealer}) : {@code sealedLink} posé, {@code link} retiré. BSON brut ; chaque écriture est conditionnée
 * par le lien lu (idempotente). Tant qu'il n'est pas converti, un tel email n'est pas envoyé
 * ({@link EmailOutbox} exige {@code sealedLink}). Retrait : quand le journal de chaque environnement l'a inscrite
 * (les emails ont au plus {@code EMAIL_VERIFICATION_TTL} de durée de vie).
 */
@Component
public class OutboxLinkSealingMigration implements DataMigration {

    public static final String ID = "006-email-outbox-sealed-links";

    private final MongoTemplate mongo;
    private final LinkSealer sealer;

    public OutboxLinkSealingMigration(MongoTemplate mongo, LinkSealer sealer) {
        this.mongo = mongo;
        this.sealer = sealer;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public int migrate() {
        MongoCollection<Document> outbox = mongo.getCollection(mongo.getCollectionName(OutboxEmail.class));
        int changed = 0;
        List<Document> clear = outbox.find(Filters.exists("link")).into(new ArrayList<>());
        for (Document doc : clear) {
            Object id = doc.get("_id");
            Object link = doc.get("link");
            if (link instanceof String text) {
                changed += (int) outbox.updateOne(Filters.and(Filters.eq("_id", id), Filters.eq("link", text)),
                        Updates.combine(Updates.set("sealedLink", sealer.seal(text, String.valueOf(id))),
                                Updates.unset("link"))).getModifiedCount();
            } else {
                changed += (int) outbox.deleteOne(Filters.and(Filters.eq("_id", id), Filters.eq("link", link)))
                        .getDeletedCount();
            }
        }
        return changed;
    }
}
