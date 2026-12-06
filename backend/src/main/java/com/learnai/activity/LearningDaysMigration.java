package com.learnai.activity;

import com.learnai.migration.DataMigration;
import com.learnai.user.LearnerTimeZones;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * Story #29 : reconstitue {@code learning_days} à partir des traces datées déjà en base, pour que la série de jours
 * des apprenants existants ne reparte pas de zéro : tentatives d'examen ({@code attemptedAt}), réponses et quiz
 * passés de rappel ({@code answeredAt}, {@code skippedAt}), états de flashcards ({@code introducedAt},
 * {@code lastReviewedAt} : seule la dernière révision de chaque carte est connue), dernière section ouverte
 * ({@code course_progress.lastSectionAt}) et dernière lecture ({@code course_section_reads.updatedAt}). Jour =
 * fuseau effectif actuel de l'apprenant. Lit les collections BRUTES (le package {@code activity} ne dépend
 * d'aucun package métier). Idempotente : {@code $max} du nombre d'actions, {@code $addToSet}, {@code $min/$max}
 * des dates (rejouée, elle ne change rien).
 */
@Component
public class LearningDaysMigration implements DataMigration {

    public static final String ID = "012-learning-days";

    /** Collection, champ date, type d'action. */
    record Source(String collection, String field, ActivityKind kind) {
    }

    static final List<Source> SOURCES = List.of(
            new Source("exam_attempts", "attemptedAt", ActivityKind.EXAM_ATTEMPT),
            new Source("section_recall_answers", "answeredAt", ActivityKind.RECALL_ANSWER),
            new Source("section_recall_skips", "skippedAt", ActivityKind.RECALL_SKIP),
            new Source("flashcard_review_states", "introducedAt", ActivityKind.FLASHCARD_REVIEW),
            new Source("flashcard_review_states", "lastReviewedAt", ActivityKind.FLASHCARD_REVIEW),
            new Source("course_progress", "lastSectionAt", ActivityKind.SECTION_READ),
            new Source("course_section_reads", "updatedAt", ActivityKind.SECTION_READ));

    private final MongoTemplate mongo;
    private final LearnerTimeZones zones;

    public LearningDaysMigration(MongoTemplate mongo, LearnerTimeZones zones) {
        this.mongo = mongo;
        this.zones = zones;
    }

    @Override
    public String id() {
        return ID;
    }

    private static final class Day {
        int events;
        final Set<ActivityKind> kinds = EnumSet.noneOf(ActivityKind.class);
        Instant first;
        Instant last;
    }

    @Override
    public int migrate() {
        Map<String, ZoneId> zoneByUser = new HashMap<>();
        Map<String, Map<String, Day>> days = new HashMap<>();
        for (Source source : SOURCES) {
            Query query = Query.query(Criteria.where("userId").exists(true).and(source.field()).exists(true));
            query.fields().include("userId", source.field());
            for (Document doc : mongo.find(query, Document.class, source.collection())) {
                Object userId = doc.get("userId");
                Object at = doc.get(source.field());
                if (!(userId instanceof String uid) || !(at instanceof Date date)) {
                    continue;
                }
                Instant instant = date.toInstant();
                ZoneId zone = zoneByUser.computeIfAbsent(uid, zones::zoneOf);
                Day day = days.computeIfAbsent(uid, u -> new HashMap<>())
                        .computeIfAbsent(LocalDate.ofInstant(instant, zone).toString(), d -> new Day());
                day.events++;
                day.kinds.add(source.kind());
                day.first = day.first == null || instant.isBefore(day.first) ? instant : day.first;
                day.last = day.last == null || instant.isAfter(day.last) ? instant : day.last;
            }
        }
        int written = 0;
        for (Map.Entry<String, Map<String, Day>> user : days.entrySet()) {
            for (Map.Entry<String, Day> entry : user.getValue().entrySet()) {
                Day day = entry.getValue();
                Update update = new Update()
                        .setOnInsert("userId", user.getKey())
                        .setOnInsert("day", entry.getKey())
                        .max("events", day.events)
                        .min("firstAt", day.first)
                        .max("lastAt", day.last);
                update.addToSet("kinds").each(day.kinds.stream().map(Enum::name).toArray());
                mongo.upsert(Query.query(Criteria.where("_id").is(LearningDay.key(user.getKey(), entry.getKey()))),
                        update, LearningDay.class);
                written++;
            }
        }
        return written;
    }
}
