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
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Story #63 : temps d'apprentissage (collection {@code study_time}, {@link StudyTimeEntry}).
 * <ul>
 *   <li>{@link #creditReading} : temps ACTIF sur une section, déclaré par le navigateur par tranches
 *   ({@link #MAX_REPORT_SECONDS} au plus) ; le serveur ne crédite jamais plus que le temps écoulé depuis la
 *   déclaration précédente de l'apprenant (horloge {@code study_time_clocks} {_id userId, lastAt}, écriture
 *   conditionnée ; story #157 : l'horloge n'avance que du temps crédité, {@link #allowance}) ;</li>
 *   <li>{@link #creditActivity} (story #157) : même règle pour le temps actif des quiz, du glossaire et de
 *   l'exercice de code ;</li>
 *   <li>{@link #credit} : temps mesuré par le serveur (examen, séance de révision), plafonné par l'appelant ;</li>
 *   <li>{@link #week} : PIPELINE D'AGRÉGATION ({@code $match} apprenant + jours de la semaine, {@code $group} par
 *   jour et origine) puis assemblage pur {@link WeeklyStudyTime#of}.</li>
 * </ul>
 * Jour = date civile du fuseau effectif de l'apprenant (cache {@link LearnerTimeZones#cachedZone}). Un échec
 * d'écriture du temps (déjà crédité) n'interrompt jamais l'action : il est gardé en mémoire et réécrit par
 * {@link #retryPending} ({@code STUDY_TIME_RETRY_INTERVAL}, story #157).
 */
@Component
public class StudyTime {

    private static final Logger log = LoggerFactory.getLogger(StudyTime.class);

    /** Plus longue tranche de lecture acceptée par déclaration (le navigateur déclare toutes les 60 s). */
    public static final int MAX_REPORT_SECONDS = 300;

    static final String CLOCKS = "study_time_clocks";

    /**
     * Story #157 : temps disponible au plus en avance sur l'horloge de l'apprenant = âge maximal d'une tranche
     * renvoyée après un échec (le navigateur oublie les tranches plus anciennes : {@code MAX_PENDING_AGE_MS}).
     */
    public static final Duration MAX_ALLOWANCE = Duration.ofMinutes(15);

    /** Plus grand nombre d'écritures gardées en mémoire pour réécriture. */
    static final int MAX_PENDING = 10_000;

    private final java.util.Queue<Pending> pending = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private final java.util.concurrent.atomic.AtomicInteger pendingCount = new java.util.concurrent.atomic.AtomicInteger();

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
     * {@code section} du cours, dans la limite du temps disponible ({@link #allowance}).
     *
     * @return secondes réellement créditées (0 possible)
     */
    public long creditReading(String userId, String courseId, int section, int reportedSeconds) {
        return creditDeclared(userId, StudySource.READING, courseId, section, reportedSeconds);
    }

    /**
     * Story #157 : temps ACTIF déclaré par le navigateur pour une activité sans mesure serveur (quiz hebdomadaire et
     * quiz mixte => {@link StudySource#QUIZ}, glossaire => {@link StudySource#GLOSSARY}, exercice de code =>
     * {@link StudySource#PRACTICE}) ; même plafond que la lecture (horloge commune : deux onglets ne cumulent pas).
     */
    public long creditActivity(String userId, StudySource source, int reportedSeconds) {
        return creditDeclared(userId, source, null, null, reportedSeconds);
    }

    private long creditDeclared(String userId, StudySource source, String courseId, Integer section,
                                int reportedSeconds) {
        Instant now = clock.instant();
        long credited = consumeAllowance(userId, reportedSeconds, now);
        if (credited > 0) {
            Pending entry = new Pending(userId, source, courseId, section, credited, now);
            try {
                write(entry);
            } catch (RuntimeException e) {
                keep(entry, e); // horloge déjà avancée : le temps est réécrit plus tard, jamais perdu
            }
        }
        return credited;
    }

    /**
     * Avance l'horloge de l'apprenant du temps crédité (écriture conditionnée par la valeur lue, 5 essais) ; une
     * erreur de base remonte (rien crédité : le navigateur garde la tranche et la renverra).
     */
    private long consumeAllowance(String userId, int reportedSeconds, Instant now) {
        for (int attempt = 0; attempt < 5; attempt++) {
            Document current = mongo.getCollection(CLOCKS).find(new Document("_id", userId)).first();
            Date lastAt = current == null ? null : current.getDate("lastAt");
            Allowance allowance = allowance(reportedSeconds, lastAt == null ? null : lastAt.toInstant(), now);
            if (allowance.credited() <= 0) {
                return 0;
            }
            try {
                if (current == null) {
                    mongo.getCollection(CLOCKS).insertOne(new Document("_id", userId)
                            .append("lastAt", Date.from(allowance.nextAt())));
                    return allowance.credited();
                }
                if (mongo.getCollection(CLOCKS).updateOne(new Document("_id", userId).append("lastAt", lastAt),
                        new Document("$set", new Document("lastAt", Date.from(allowance.nextAt()))))
                        .getModifiedCount() == 1) {
                    return allowance.credited();
                }
            } catch (MongoWriteException | DuplicateKeyException e) {
                // insertion concurrente : relire
            }
        }
        return 0; // concurrence persistante : un autre onglet a consommé le temps disponible
    }

    /** Temps créditable et nouvelle horloge (pur). */
    public record Allowance(long credited, Instant nextAt) {
    }

    /**
     * Temps créditable (pur, story #157) : l'horloge {@code previousAt} marque le temps déjà crédité ; le temps
     * DISPONIBLE va de {@code max(previousAt, now - MAX_ALLOWANCE)} à {@code now}. La déclaration (bornée à
     * {@link #MAX_REPORT_SECONDS}) en consomme au plus ce temps et l'horloge n'avance que de ce qui est crédité : une
     * tranche RENVOYÉE après un échec (réseau, base indisponible) reste créditable si elle date de moins de
     * {@link #MAX_ALLOWANCE}, tandis que plusieurs onglets ou un client qui exagère ne dépassent jamais le temps réel
     * de plus de {@link #MAX_ALLOWANCE}. Première déclaration ({@code previousAt} null) : créditée telle quelle.
     */
    public static Allowance allowance(int reportedSeconds, Instant previousAt, Instant now) {
        long reported = Math.max(0, Math.min(reportedSeconds, MAX_REPORT_SECONDS));
        if (previousAt == null) {
            return new Allowance(reported, now);
        }
        if (previousAt.isAfter(now)) {
            return new Allowance(0, previousAt); // horloge en avance
        }
        Instant start = previousAt.isBefore(now.minus(MAX_ALLOWANCE)) ? now.minus(MAX_ALLOWANCE) : previousAt;
        long available = Duration.between(start, now).toSeconds();
        long credited = Math.min(reported, available);
        return new Allowance(credited, start.plusSeconds(credited));
    }

    /** Secondes créditables (pur) : voir {@link #allowance}. */
    public static long creditable(int reportedSeconds, Instant previousAt, Instant now) {
        return allowance(reportedSeconds, previousAt, now).credited();
    }

    /**
     * Temps mesuré par le serveur ({@code duration} déjà plafonnée) ; arrondi à la seconde ; jamais d'exception :
     * story #157 : un échec d'écriture est gardé en file et réécrit par {@link #retryPending}.
     */
    public void credit(String userId, StudySource source, String courseId, Duration duration) {
        long seconds = duration == null ? 0 : Math.max(0, duration.toSeconds());
        if (seconds <= 0) {
            return;
        }
        Pending entry = new Pending(userId, source, courseId, null, seconds, clock.instant());
        try {
            write(entry);
        } catch (RuntimeException e) {
            keep(entry, e);
        }
    }

    /** Temps à écrire (jour calculé à l'écriture, à l'heure {@code at} de l'action, dans le fuseau de l'apprenant). */
    record Pending(String userId, StudySource source, String courseId, Integer section, long seconds, Instant at) {
    }

    private void write(Pending entry) {
        add(entry.userId(), zones.cachedZone(entry.userId()).zone(), entry.source(), entry.courseId(),
                entry.section(), entry.seconds(), entry.at());
    }

    private void keep(Pending entry, RuntimeException cause) {
        if (pendingCount.incrementAndGet() > MAX_PENDING) {
            pendingCount.decrementAndGet();
            log.error("Study time of {} ({}) lost: retry queue full: {}", entry.userId(), entry.source(),
                    cause.toString());
            return;
        }
        pending.add(entry);
        log.warn("Study time of {} ({}) not recorded yet, will retry: {}", entry.userId(), entry.source(),
                cause.toString());
    }

    /** Temps en attente de réécriture (tests, supervision). */
    public int pendingCount() {
        return pendingCount.get();
    }

    /**
     * Story #157 : réécrit, dans l'ordre et dans le jour de l'action, le temps qui n'a pas pu être écrit ; s'arrête
     * au premier échec (base encore indisponible).
     *
     * @return nombre d'entrées écrites
     */
    @Scheduled(initialDelayString = "${app.study-time.retry-interval:PT1M}",
            fixedDelayString = "${app.study-time.retry-interval:PT1M}")
    public int retryPending() {
        int written = 0;
        Pending entry;
        while ((entry = pending.peek()) != null) {
            try {
                write(entry);
            } catch (RuntimeException e) {
                log.warn("Study time retry failed, {} pending: {}", pendingCount.get(), e.toString());
                break;
            }
            pending.poll();
            pendingCount.decrementAndGet();
            written++;
        }
        return written;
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

    /**
     * Story #161 : secondes de lecture ({@link StudySource#READING}) créditées à l'apprenant sur une section, tous
     * jours confondus (1 requête ; quelques documents : un par jour de lecture de la section).
     */
    public long readingSeconds(String userId, String courseId, int section) {
        Query query = Query.query(Criteria.where("userId").is(userId).and("source").is(StudySource.READING.name())
                .and("courseId").is(courseId).and("section").is(section));
        query.fields().include("seconds");
        long total = 0;
        for (Document doc : mongo.find(query, Document.class, StudyTimeEntry.COLLECTION)) {
            if (doc.get("seconds") instanceof Number n) {
                total += n.longValue();
            }
        }
        return total;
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
