package com.learnai.progress;

import com.learnai.migration.DataMigration;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * Story #94 : retire de {@code course_progress} l'ancienne copie d'affichage des sections lues
 * ({@code sectionsRead}, {@code totalSections}) ; la seule liste est désormais {@code course_section_reads} (la
 * roadmap la compte avec les sections actuelles du cours). Idempotente ({@code $unset} des documents qui ont
 * encore l'un des champs). Une copie qui réapparaîtrait (sauvegarde ancienne) est sans effet : elle n'est plus lue
 * et la prochaine ouverture d'une section du cours l'efface.
 */
@Component
public class ProgressSectionCopiesMigration implements DataMigration {

    public static final String ID = "011-progress-section-copies";

    private final MongoTemplate mongo;

    public ProgressSectionCopiesMigration(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public int migrate() {
        Query withCopy = Query.query(new Criteria().orOperator(Criteria.where("sectionsRead").exists(true),
                Criteria.where("totalSections").exists(true)));
        return (int) mongo.updateMulti(withCopy, new Update().unset("sectionsRead").unset("totalSections"),
                CourseProgress.class).getModifiedCount();
    }
}
