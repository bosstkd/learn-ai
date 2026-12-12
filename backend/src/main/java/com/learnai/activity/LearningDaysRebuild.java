package com.learnai.activity;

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
 * Reconstitution de {@code learning_days} à partir des traces datées que les actions d'apprentissage laissent en
 * base (story #29, factorisée story #113) : utilisée par les migrations 012 et 013 (tout l'historique) et par la
 * réparation au démarrage ({@link LearningDaysStartupRepair}, période récente). Lit les collections BRUTES (le
 * package {@code activity} ne dépend d'aucun package métier). Jour = fuseau effectif actuel de l'apprenant.
 * Idempotente : {@code $max} du nombre d'actions, {@code $addToSet}, {@code $min/$max} des dates ; un jour CRÉÉ
 * ainsi porte {@code rebuilt: true} (activité peut-être incomplète), un jour existant garde son marquage.
 */
@Component
public class LearningDaysRebuild {

    /** Collection, champ date, type d'action. */
    public record Source(String collection, String field, ActivityKind kind) {
    }

    /**
     * Toutes les traces connues (story #113) : celles de la migration 012, plus la date de DÉBUT de chaque cours
     * ({@code course_progress.updatedAt} : posée à la première section ouverte, puis à la validation par examen,
     * deux actions comptées) et les copies de secours des états de flashcards (état disparu ou déplacé).
     * Story #156 : + la date de chaque section TERMINÉE ({@code course_section_reads.completionDates}, tableau) :
     * un jour où l'apprenant n'a fait que terminer de nouvelles sections est retrouvé. Restent inconnues : les
     * révisions intermédiaires d'une même carte et les simples réaffichages intermédiaires d'un même cours.
     */
    public static final List<Source> ALL_SOURCES = List.of(
            new Source("exam_attempts", "attemptedAt", ActivityKind.EXAM_ATTEMPT),
            new Source("section_recall_answers", "answeredAt", ActivityKind.RECALL_ANSWER),
            new Source("section_recall_skips", "skippedAt", ActivityKind.RECALL_SKIP),
            new Source("flashcard_review_states", "introducedAt", ActivityKind.FLASHCARD_REVIEW),
            new Source("flashcard_review_states", "lastReviewedAt", ActivityKind.FLASHCARD_REVIEW),
            new Source("flashcard_review_state_backups", "introducedAt", ActivityKind.FLASHCARD_REVIEW),
            new Source("flashcard_review_state_backups", "lastReviewedAt", ActivityKind.FLASHCARD_REVIEW),
            // story #62 : début d'un cours = 1re section lue pour la première fois (section terminée)
            new Source("course_progress", "updatedAt", ActivityKind.SECTION_COMPLETED),
            new Source("course_progress", "lastSectionAt", ActivityKind.SECTION_READ),
            new Source("course_section_reads", "updatedAt", ActivityKind.SECTION_READ),
            // story #156 : date de CHAQUE section terminée (fin vue pour la 1re fois), tableau de dates
            new Source("course_section_reads", "completionDates", ActivityKind.SECTION_COMPLETED));

    private final MongoTemplate mongo;
    private final LearnerTimeZones zones;

    public LearningDaysRebuild(MongoTemplate mongo, LearnerTimeZones zones) {
        this.mongo = mongo;
        this.zones = zones;
    }

    private static final class Day {
        int events;
        final Set<ActivityKind> kinds = EnumSet.noneOf(ActivityKind.class);
        Instant first;
        Instant last;
    }

    /**
     * Reconstitue les jours des traces de {@code sources} datées d'au moins {@code since} ({@code null} = toutes).
     *
     * @return nombre de jours écrits (créés ou complétés)
     */
    public int rebuild(List<Source> sources, Instant since) {
        Map<String, ZoneId> zoneByUser = new HashMap<>();
        Map<String, Map<String, Day>> days = new HashMap<>();
        for (Source source : sources) {
            Criteria criteria = Criteria.where("userId").exists(true);
            criteria = since == null ? criteria.and(source.field()).exists(true)
                    : criteria.and(source.field()).gte(Date.from(since));
            Query query = Query.query(criteria);
            query.fields().include("userId", source.field());
            for (Document doc : mongo.find(query, Document.class, source.collection())) {
                Object userId = doc.get("userId");
                if (!(userId instanceof String uid)) {
                    continue;
                }
                for (Instant instant : datesOf(doc.get(source.field()), since)) {
                    ZoneId zone = zoneByUser.computeIfAbsent(uid, zones::zoneOf);
                    Day day = days.computeIfAbsent(uid, u -> new HashMap<>())
                            .computeIfAbsent(LocalDate.ofInstant(instant, zone).toString(), d -> new Day());
                    day.events++;
                    day.kinds.add(source.kind());
                    day.first = day.first == null || instant.isBefore(day.first) ? instant : day.first;
                    day.last = day.last == null || instant.isAfter(day.last) ? instant : day.last;
                }
            }
        }
        int written = 0;
        for (Map.Entry<String, Map<String, Day>> user : days.entrySet()) {
            for (Map.Entry<String, Day> entry : user.getValue().entrySet()) {
                Day day = entry.getValue();
                Update update = new Update()
                        .setOnInsert("userId", user.getKey())
                        .setOnInsert("day", entry.getKey())
                        .setOnInsert("rebuilt", true)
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

    /**
     * Dates d'un champ (pur) : une date, ou un TABLEAU de dates (story #156 : {@code completionDates}), celles
     * antérieures à {@code since} écartées (un tableau est sélectionné dès qu'UNE de ses dates est récente).
     */
    static List<Instant> datesOf(Object value, Instant since) {
        List<Instant> dates = new java.util.ArrayList<>();
        if (value instanceof Date date) {
            dates.add(date.toInstant());
        } else if (value instanceof List<?> list) {
            list.stream().filter(Date.class::isInstance).map(d -> ((Date) d).toInstant()).forEach(dates::add);
        }
        if (since != null) {
            dates.removeIf(d -> d.isBefore(since));
        }
        return dates;
    }
}
