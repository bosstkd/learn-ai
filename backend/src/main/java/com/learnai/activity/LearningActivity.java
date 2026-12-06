package com.learnai.activity;

import com.learnai.user.LearnerTimeZones;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * Journal des jours d'apprentissage (story #29, collection {@code learning_days}, {@link LearningDay}) : appelé
 * après chaque action d'apprentissage réussie (section affichée, examen corrigé, flashcard révisée, question de
 * rappel répondue ou quiz passé). Jour = date civile dans le fuseau EFFECTIF de l'apprenant
 * ({@link LearnerTimeZones#zoneOf}, 1 lecture, sauf si l'appelant le connaît déjà) ; 1 upsert atomique.
 * Un échec d'écriture est journalisé (WARN) et n'interrompt jamais l'action de l'apprenant.
 */
@Component
public class LearningActivity {

    private static final Logger log = LoggerFactory.getLogger(LearningActivity.class);

    private final MongoTemplate mongo;
    private final LearnerTimeZones zones;
    private final Clock clock;

    public LearningActivity(MongoTemplate mongo, LearnerTimeZones zones, Clock clock) {
        this.mongo = mongo;
        this.zones = zones;
        this.clock = clock;
    }

    /** Action d'apprentissage maintenant, jour du fuseau effectif de l'apprenant. */
    public void record(String userId, ActivityKind kind) {
        try {
            record(userId, kind, zones.zoneOf(userId));
        } catch (RuntimeException e) {
            log.warn("Learning activity of {} not recorded: {}", userId, e.toString());
        }
    }

    /** Action d'apprentissage maintenant, jour du fuseau {@code zone}. */
    public void record(String userId, ActivityKind kind, ZoneId zone) {
        Instant now = clock.instant();
        try {
            try {
                upsert(userId, LocalDate.ofInstant(now, zone).toString(), kind, now, 1);
            } catch (DuplicateKeyException e) {
                upsert(userId, LocalDate.ofInstant(now, zone).toString(), kind, now, 1); // insertion concurrente
            }
        } catch (RuntimeException e) {
            log.warn("Learning activity of {} not recorded: {}", userId, e.toString());
        }
    }

    /**
     * Upsert du jour {@code day} : {@code events} augmenté de {@code increment}, {@code kind} ajouté,
     * {@code firstAt}/{@code lastAt} = min/max.
     */
    void upsert(String userId, String day, ActivityKind kind, Instant at, int increment) {
        Query query = Query.query(Criteria.where("_id").is(LearningDay.key(userId, day)));
        Update update = new Update()
                .setOnInsert("userId", userId)
                .setOnInsert("day", day)
                .inc("events", increment)
                .addToSet("kinds", kind)
                .min("firstAt", at)
                .max("lastAt", at);
        mongo.upsert(query, update, LearningDay.class);
    }

    /** Jours actifs de l'apprenant, du plus récent au plus ancien (projection sur {@code day}, index). */
    public List<LocalDate> activeDays(String userId) {
        Query query = Query.query(Criteria.where("userId").is(userId)).with(Sort.by(Sort.Direction.DESC, "day"));
        query.fields().include("day");
        return mongo.find(query, org.bson.Document.class, LearningDay.COLLECTION).stream()
                .map(d -> LocalDate.parse(d.getString("day"))).toList();
    }
}
