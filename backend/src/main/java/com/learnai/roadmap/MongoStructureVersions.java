package com.learnai.roadmap;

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
 * Version de structure stockée dans la collection {@value #COLLECTION}, document {@code {_id: "roadmaps",
 * version, changedAt}}. Lecture = 1 requête par identifiant ; incrément = 1 {@code findAndModify} atomique
 * (upsert). Après une modification faite directement en base, l'incrémenter à la main :
 * {@code db.structure_versions.updateOne({_id: "roadmaps"}, {$inc: {version: 1}}, {upsert: true})}.
 */
@Component
public class MongoStructureVersions implements StructureVersions {

    public static final String COLLECTION = "structure_versions";
    public static final String ROADMAPS = "roadmaps";

    private final MongoTemplate mongo;
    private final Clock clock;

    public MongoStructureVersions(MongoTemplate mongo, Clock clock) {
        this.mongo = mongo;
        this.clock = clock;
    }

    @Override
    public long current() {
        Document doc = mongo.findById(ROADMAPS, Document.class, COLLECTION);
        return doc == null ? 0 : versionOf(doc);
    }

    @Override
    public long bump() {
        Document doc = mongo.findAndModify(Query.query(Criteria.where("_id").is(ROADMAPS)),
                new Update().inc("version", 1).set("changedAt", Date.from(clock.instant())),
                FindAndModifyOptions.options().upsert(true).returnNew(true), Document.class, COLLECTION);
        return doc == null ? current() : versionOf(doc);
    }

    private static long versionOf(Document doc) {
        Object version = doc.get("version");
        return version instanceof Number n ? n.longValue() : 0;
    }
}
