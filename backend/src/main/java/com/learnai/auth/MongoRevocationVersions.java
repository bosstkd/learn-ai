package com.learnai.auth;

import java.time.Clock;
import java.util.Date;
import org.bson.Document;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * Compteur de révocations dans la collection {@value #COLLECTION}, document {@code {_id: "sessions", version,
 * changedAt}} : lecture = 1 requête par identifiant, incrément = 1 {@code findAndModify} atomique (upsert).
 */
@Component
public class MongoRevocationVersions implements RevocationVersions {

    public static final String COLLECTION = "session_revocation_versions";
    public static final String ID = "sessions";

    private final MongoTemplate mongo;
    private final Clock clock;

    public MongoRevocationVersions(MongoTemplate mongo, Clock clock) {
        this.mongo = mongo;
        this.clock = clock;
    }

    @Override
    public long current() {
        Document doc = mongo.findById(ID, Document.class, COLLECTION);
        return doc == null ? 0 : versionOf(doc);
    }

    @Override
    public long bump() {
        Document doc = mongo.findAndModify(Query.query(Criteria.where("_id").is(ID)),
                new Update().inc("version", 1).set("changedAt", Date.from(clock.instant())),
                FindAndModifyOptions.options().upsert(true).returnNew(true), Document.class, COLLECTION);
        return doc == null ? current() : versionOf(doc);
    }

    private static long versionOf(Document doc) {
        return doc.get("version") instanceof Number n ? n.longValue() : 0;
    }
}
