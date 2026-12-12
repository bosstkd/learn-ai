package com.learnai.activity;

import com.learnai.user.LearnerTimeZones;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;
import com.mongodb.MongoWriteException;
import com.mongodb.MongoCommandException;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * Story #63 : temps d'apprentissage (collection {@code study_time}, {@link StudyTimeEntry}).
 * <ul>
 *   <li>{@link #creditReading} : temps ACTIF sur une section, déclaré par le navigateur par tranches
 *   ({@link #MAX_REPORT_SECONDS} au plus) ; le serveur ne crédite jamais plus que le temps écoulé depuis la
 *   déclaration précédente de l'apprenant (horloge {@code study_time_clocks} {_id userId, lastAt}, findAndModify) :
 *   plusieurs onglets ou un client qui exagère ne dépassent pas le temps réel ;</li>
 *   <li>{@link #credit} : temps mesuré par le serveur (examen, séance de révision), plafonné par l'appelant ;</li>
 *   <li>{@link #week} : PIPELINE D'AGRÉGATION ({@code $match} apprenant + jours de la semaine, {@code $group} par
 *   jour et origine) puis assemblage pur {@link WeeklyStudyTime#of}.</li>
 * </ul>
 * Jour = date civile du fuseau effectif de l'apprenant (cache {@link LearnerTimeZones#cachedZone}). Un échec
 * d'écriture du temps mesuré par le serveur n'interrompt jamais l'action (WARN).
 */
@Component
public class StudyTime {

    private static final Logger log = LoggerFactory.getLogger(StudyTime.class);

    /** Plus longue tranche de lecture acceptée par déclaration (le navigateur déclare toutes les 60 s). */
    public static final int MAX_REPORT_SECONDS = 300;

    static final String CLOCKS = "study_time_clocks";

    private final MongoTemplate mongo;
    private final LearnerTimeZones zones;
    private final Clock clock;

    public StudyTime(MongoTemplate mongo, LearnerTimeZones zones, Clock clock) {
        this.mongo = mongo;
        this.zones = zones;
        this.clock = clock;
    }

    /**
     * Crédite au plus {@code reportedSeconds} (1..{@link #MAX_REPORT_SECONDS}) de lecture de la section
     * {@code section} du cours, sans dépasser le temps écoulé depuis la déclaration précédente de l'apprenant.
     *
     * @return secondes réellement créditées (0 possible)
     */
    public long creditReading(String userId, String courseId, int section, int reportedSeconds) {
        Instant now = clock.instant();
        Document previous;
        try {
            previous = touchClock(userId, now);
        } catch (MongoWriteException | MongoCommandException | DuplicateKeyException e) {
            previous = touchClock(userId, now); // insertion concurrente : devient une mise à jour
        }
        Date lastAt = previous == null ? null : previous.getDate("lastAt");
        long credited = creditable(reportedSeconds, lastAt == null ? null : lastAt.toInstant(), now);
        if (credited > 0) {
            add(userId, zones.cachedZone(userId).zone(), StudySource.READING, courseId, section, credited, now);
        }
        return credited;
    }

    private Document touchClock(String userId, Instant now) {
        return mongo.getCollection(CLOCKS).findOneAndUpdate(new Document("_id", userId),
                new Document("$set", new Document("lastAt", Date.from(now))),
                new FindOneAndUpdateOptions().upsert(true));
    }

    /**
     * Secondes créditables (pur) : la déclaration bornée à {@link #MAX_REPORT_SECONDS}, puis au temps écoulé depuis
     * la déclaration précédente ({@code previousAt} null = première déclaration).
     */
    public static long creditable(int reportedSeconds, Instant previousAt, Instant now) {
        long reported = Math.max(0, Math.min(reportedSeconds, MAX_REPORT_SECONDS));
        if (previousAt == null) {
            return reported;
        }
        long elapsed = Math.max(0, Duration.between(previousAt, now).toSeconds());
        return Math.min(reported, elapsed);
    }

    /** Temps mesuré par le serveur ({@code duration} déjà plafonnée) ; arrondi à la seconde ; jamais d'exception. */
    public void credit(String userId, StudySource source, String courseId, Duration duration) {
        long seconds = duration == null ? 0 : Math.max(0, duration.toSeconds());
        if (seconds <= 0) {
            return;
        }
        try {
            add(userId, zones.cachedZone(userId).zone(), source, courseId, null, seconds, clock.instant());
        } catch (RuntimeException e) {
            log.warn("Study time of {} ({}) not recorded: {}", userId, source, e.toString());
        }
    }

    private void add(String userId, ZoneId zone, StudySource source, String courseId, Integer section,
                     long seconds, Instant now) {
        String day = LocalDate.ofInstant(now, zone).toString();
        String id = StudyTimeEntry.key(userId, day, source, courseId, section);
        Update update = new Update().inc("seconds", seconds).set("updatedAt", now)
                .setOnInsert("userId", userId).setOnInsert("day", day).setOnInsert("source", source)
                .setOnInsert("courseId", courseId).setOnInsert("section", section);
        Query query = Query.query(Criteria.where("_id").is(id));
        try {
            mongo.upsert(query, update, StudyTimeEntry.class);
        } catch (DuplicateKeyException e) {
            mongo.upsert(query, update, StudyTimeEntry.class); // insertion concurrente
        }
    }

    /** Temps de la semaine de {@code today} (1 agrégation). */
    public WeeklyStudyTime week(String userId, LocalDate today) {
        LocalDate start = WeeklyStudyTime.weekStart(today);
        Aggregation pipeline = Aggregation.newAggregation(
                Aggregation.match(Criteria.where("userId").is(userId)
                        .and("day").gte(start.toString()).lte(start.plusDays(6).toString())),
                Aggregation.group("day", "source").sum("seconds").as("seconds"));
        List<WeeklyStudyTime.Row> rows = mongo.aggregate(pipeline, StudyTimeEntry.COLLECTION, Document.class)
                .getMappedResults().stream().map(StudyTime::row).toList();
        return WeeklyStudyTime.of(today, rows);
    }

    private static WeeklyStudyTime.Row row(Document doc) {
        Object idValue = doc.get("_id");
        Document id = idValue instanceof Document d ? d : doc;
        StudySource source;
        try {
            source = StudySource.valueOf(String.valueOf(id.get("source")));
        } catch (IllegalArgumentException e) {
            source = null;
        }
        Object seconds = doc.get("seconds");
        return new WeeklyStudyTime.Row(id.get("day") == null ? null : String.valueOf(id.get("day")), source,
                seconds instanceof Number n ? n.longValue() : 0);
    }
}
