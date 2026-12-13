package com.learnai.progress;

import com.learnai.migration.DataMigration;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.TreeSet;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

/**
 * Story #161 : sections lues AVANT la story #156 (aucun état « terminée », aucune date). Jusqu'à la story #156, une
 * section affichée comptait comme terminée (série, story #62) : ces sections reçoivent donc l'état terminé
 * ({@code completedSections} = {@code readSections}) et les SEULES dates connues pour ce cours dans
 * {@code completionDates} : début du cours ({@code course_progress.updatedAt}, s'il n'est pas postérieur) et
 * dernière lecture ({@code course_section_reads.updatedAt}), dédoublonnées, triées, au plus une par section ;
 * {@code legacyCompletion: true} marque ces dates APPROCHÉES. La reconstitution des jours
 * ({@code LearningDaysRebuild}) les relit comme des sections terminées.
 *
 * <p>Seuls les documents SANS {@code completedSections} sont touchés (écriture conditionnée par cette absence :
 * idempotente, sans effet sur une fin vue entre-temps). Limite : une section affichée après la story #156 sans
 * que sa fin ait été vue, dans un document qui n'a encore aucune section terminée, est elle aussi considérée
 * terminée (comme avant la story #156).
 */
@Component
public class LegacySectionCompletionsMigration implements DataMigration {

    public static final String ID = "016-legacy-section-completions";

    static final String READS = "course_section_reads";
    static final String PROGRESS = "course_progress";

    private final MongoTemplate mongo;

    public LegacySectionCompletionsMigration(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public int migrate() {
        int changed = 0;
        Document legacy = new Document("completedSections", new Document("$exists", false))
                .append("readSections.0", new Document("$exists", true));
        for (Document reading : mongo.getCollection(READS).find(legacy)) {
            List<Integer> read = integers(reading.get("readSections"));
            if (read.isEmpty()) {
                continue;
            }
            Date startedAt = startOf(reading.getString("userId"), reading.getString("courseId"));
            Date lastAt = reading.get("updatedAt") instanceof Date d ? d : null;
            List<Date> dates = completionDates(read.size(), startedAt, lastAt);
            Document set = new Document("completedSections", read).append("legacyCompletion", true);
            if (!dates.isEmpty() && reading.get("completionDates") == null) {
                set.append("completionDates", dates);
            }
            Document filter = new Document("_id", reading.get("_id"))
                    .append("completedSections", new Document("$exists", false));
            changed += (int) mongo.getCollection(READS).updateOne(filter, new Document("$set", set))
                    .getModifiedCount();
        }
        return changed;
    }

    private Date startOf(String userId, String courseId) {
        if (userId == null || courseId == null) {
            return null;
        }
        Document progress = mongo.getCollection(PROGRESS)
                .find(new Document("userId", userId).append("courseId", courseId)).first();
        return progress != null && progress.get("updatedAt") instanceof Date d ? d : null;
    }

    /**
     * Dates connues (pur) : début du cours s'il n'est pas postérieur à la dernière lecture, puis dernière lecture ;
     * dédoublonnées, triées, au plus {@code sections}.
     */
    static List<Date> completionDates(int sections, Date startedAt, Date lastReadAt) {
        TreeSet<Date> dates = new TreeSet<>();
        if (lastReadAt != null) {
            dates.add(lastReadAt);
        }
        if (startedAt != null && (lastReadAt == null || !startedAt.after(lastReadAt))) {
            dates.add(startedAt);
        }
        List<Date> sorted = new ArrayList<>(dates);
        return sorted.subList(0, Math.min(Math.max(0, sections), sorted.size()));
    }

    private static List<Integer> integers(Object value) {
        List<Integer> out = new ArrayList<>();
        if (value instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof Number n && !out.contains(n.intValue())) {
                    out.add(n.intValue());
                }
            }
        }
        return out;
    }
}
