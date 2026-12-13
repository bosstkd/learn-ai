package com.learnai.content;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.course.CourseContent;
import com.learnai.course.CourseContentSeeder;
import com.learnai.exam.ExamBankSeeder;
import com.learnai.exam.ExamMergeConflictRepository;
import com.learnai.exam.ExamQuestion;
import com.learnai.exam.ExamQuestionRepository;
import com.learnai.exam.ExamQuestionRevision;
import com.learnai.exam.ExamQuestionRevisionRepository;
import com.learnai.flashcard.Flashcard;
import com.learnai.flashcard.FlashcardSeeder;
import com.learnai.roadmap.RoadmapSeeder;
import com.learnai.support.InMemoryMongo;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Story #128 : migration {@code 014-localized-content} sur une base à l'ANCIEN format (chaînes) : textes convertis en
 * {@code {en}}, empreintes et journal migrés dans le même traitement ; rejouée, elle ne change rien ; l'import qui
 * suit (redémarrage) n'écrit rien, n'inscrit aucune révision et ne signale aucun conflit ({@code overwrittenEdits}) ;
 * les données des apprenants (progressions, tentatives, cartes, jours, échéances) sont intactes. Story #131 : sans les
 * traductions livrées (base d'AVANT la story #128 : contenu anglais seul, aucun fichier {@code i18n/fr}).
 */
@SpringBootTest(properties = "app.content.translations-dir=classpath*:i18n-none")
class LocalizedContentMigrationIntegrationTest {

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry, "learnai-test-without-translations"); // base propre : contenu anglais seul
    }

    private static final List<String> CONTENT = List.of("roadmaps", "steps", "courses", "course_contents",
            "exam_questions", "exam_question_revisions", "flashcards");
    private static final List<String> LEARNERS = List.of("course_progress", "exam_attempts", "flashcards",
            "learning_days", "flashcard_review_states", "exam_review_schedules");

    @Autowired
    private MongoTemplate mongo;
    @Autowired
    private LocalizedContentMigration migration;
    @Autowired
    private ExamBankSeeder examSeeder;
    @Autowired
    private FlashcardSeeder flashcardSeeder;
    @Autowired
    private ExamQuestionRepository questions;
    @Autowired
    private ExamQuestionRevisionRepository revisions;
    @Autowired
    private ExamMergeConflictRepository conflicts;
    @Autowired
    private RoadmapSeeder roadmapSeeder;
    @Autowired
    private CourseContentSeeder contentSeeder;

    @AfterEach
    void restore() throws Exception {
        LEARNERS.stream().filter(c -> !c.equals("flashcards")).forEach(c -> mongo.getCollection(c).deleteMany(new Document()));
        mongo.getCollection(com.learnai.flashcard.FlashcardStateBackups.COLLECTION).deleteMany(new Document());
        questions.deleteAll();
        revisions.deleteAll();
        conflicts.deleteAll();
        roadmapSeeder.load(roadmapSeeder.readDefault());
        contentSeeder.load(contentSeeder.readDefault());
        examSeeder.load();
        flashcardSeeder.load();
    }

    /** Remet un document au format d'avant la story : chaque {@code {en: x}} redevient {@code x}. */
    @SuppressWarnings("unchecked")
    static Object legacy(Object value) {
        if (value instanceof Document d) {
            if (d.size() == 1 && d.containsKey("en")) {
                return d.get("en");
            }
            Document copy = new Document();
            d.forEach((k, v) -> copy.put(k, legacy(v)));
            return copy;
        }
        if (value instanceof List<?> list) {
            List<Object> copy = new ArrayList<>();
            list.forEach(v -> copy.add(legacy(v)));
            return copy;
        }
        return value;
    }

    private void toLegacyFormat() {
        for (String collection : CONTENT) {
            for (Document d : mongo.getCollection(collection).find()) {
                mongo.getCollection(collection).replaceOne(new Document("_id", d.get("_id")), (Document) legacy(d));
            }
        }
    }

    private Map<String, Object> learnerSnapshot() {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        LEARNERS.forEach(c -> snapshot.put(c, mongo.getCollection(c).countDocuments()));
        List<Object> due = new ArrayList<>();
        mongo.getCollection("flashcard_review_states").find().sort(new Document("_id", 1))
                .forEach(d -> due.add(d.get("_id") + "=" + d.get("dueAt")));
        mongo.getCollection("exam_review_schedules").find().sort(new Document("_id", 1))
                .forEach(d -> due.add(d.get("_id") + "=" + d.get("dueAt")));
        snapshot.put("dueDates", due);
        return snapshot;
    }

    private void learnerData() {
        Date due = Date.from(Instant.parse("2027-01-15T00:00:00Z"));
        mongo.getCollection("course_progress").insertOne(new Document("userId", "u1").append("courseId", "python-basics")
                .append("status", "VALIDATED"));
        mongo.getCollection("exam_attempts").insertOne(new Document("userId", "u1").append("courseId", "python-basics")
                .append("correct", 5).append("total", 5));
        mongo.getCollection("learning_days").insertOne(new Document("_id", "u1|2026-12-01").append("userId", "u1"));
        mongo.getCollection("flashcard_review_states").insertOne(new Document("_id", "u1|python-basics:types")
                .append("userId", "u1").append("cardId", "python-basics:types").append("courseId", "python-basics")
                .append("repetitions", 1).append("intervalDays", 1).append("easeFactor", 2.5).append("dueAt", due)
                .append("lastReviewedAt", Date.from(Instant.parse("2027-01-14T08:00:00Z"))).append("lastRating", "GOOD")
                .append("reviews", 1));
        mongo.getCollection("exam_review_schedules").insertOne(new Document("_id", "u1|python-basics")
                .append("userId", "u1").append("courseId", "python-basics").append("dueAt", due));
    }

    @Test
    void theMigrationConvertsEveryStringOnceAndTheNextImportSeesNothingNew() {
        // une question modifiée EN BASE (sa version de fichier est au journal) : cas d'une fausse fusion à éviter
        ExamQuestion first = questions.findAll().stream().filter(q -> q.courseId().equals("python-basics"))
                .findFirst().orElseThrow();
        questions.save(first.withExplanation("Edited in MongoDB before the migration."));
        examSeeder.load(); // redémarrage d'avant la story : la version modifiée en base est inscrite au journal
        learnerData();
        toLegacyFormat();
        assertThat(mongo.getCollection("exam_questions").find(new Document("_id", first.id())).first()
                .get("prompt")).isInstanceOf(String.class);
        long revisionCount = revisions.count();
        Map<String, Object> before = learnerSnapshot();

        int changed = migration.migrate();
        assertThat(changed).isPositive();
        Document stored = mongo.getCollection("exam_questions").find(new Document("_id", first.id())).first();
        assertThat(stored.get("prompt", Document.class).getString("en")).isEqualTo(first.prompt());
        assertThat(stored.get("acceptedAnswers")).isInstanceOf(Document.class);
        assertThat(((List<?>) stored.get("options")).get(0)).isInstanceOfSatisfying(Document.class,
                o -> assertThat(o.get("label")).isInstanceOf(Document.class));
        Document content = mongo.getCollection("course_contents").find(new Document("_id", "python-basics")).first();
        assertThat(content.get("markdown")).isInstanceOf(Document.class);
        assertThat(((List<?>) content.get("lessonSummary")).get(0)).isInstanceOf(Document.class);
        Document section = (Document) ((List<?>) content.get("sections")).get(0);
        assertThat(section.get("title")).isInstanceOf(Document.class);
        assertThat(((List<?>) section.get("keyTakeaways")).get(0)).isInstanceOf(Document.class);
        assertThat(mongo.getCollection("courses").find(new Document("_id", "python-basics")).first().get("title"))
                .isInstanceOf(Document.class);
        assertThat(mongo.getCollection("flashcards").find().first().get("front")).isInstanceOf(Document.class);
        Document revision = mongo.getCollection("exam_question_revisions").find().first();
        assertThat(revision.get("content", Document.class).get("prompt")).isInstanceOf(Document.class);

        // rejouable : un deuxième passage ne change rien
        assertThat(migration.migrate()).isZero();

        // empreintes et journal migrés : la question modifiée en base l'est toujours, sa base de fusion est connue
        ExamQuestion edited = questions.findById(first.id()).orElseThrow();
        assertThat(edited.editedInDatabase()).isTrue();
        assertThat(revisions.findById(ExamQuestionRevision.idOf(edited.id(), edited.sourceSha256()))).isPresent();

        // redémarrage : aucune écriture, aucune nouvelle révision, aucun conflit ni WARN overwrittenEdits
        assertThat(examSeeder.load()).isZero();
        assertThat(examSeeder.lastPlan().overwrittenEdits()).isEmpty();
        assertThat(examSeeder.lastPlan().write()).isEmpty();
        assertThat(examSeeder.lastPlan().journal()).isEmpty();
        assertThat(revisions.count()).isEqualTo(revisionCount);
        assertThat(conflicts.count()).isZero();
        assertThat(questions.findById(first.id()).orElseThrow().explanation())
                .isEqualTo("Edited in MongoDB before the migration.");
        flashcardSeeder.load();

        // données des apprenants intactes (nombres et échéances)
        assertThat(learnerSnapshot()).isEqualTo(before);
        assertThat(mongo.findById("python-basics", CourseContent.class).getSections()).isNotEmpty();
        assertThat(mongo.findById("python-basics:types", Flashcard.class).front()).isNotBlank();
    }

    @Test
    void legacyDocumentsAreReadableBeforeTheMigration() {
        toLegacyFormat();
        assertThat(questions.findAll()).isNotEmpty().allSatisfy(q -> assertThat(q.prompt()).isNotBlank());
        assertThat(mongo.findById("python-basics", CourseContent.class).getSections().get(0).title()).isNotBlank();
        assertThat(mongo.findById("python-basics", com.learnai.roadmap.Course.class).getTitle()).isNotBlank();
        assertThat(revisions.findAll()).allSatisfy(r -> assertThat(r.content().prompt()).isNotBlank());
        assertThat(examSeeder.load()).isZero(); // anciennes empreintes = nouvelles : rien à réimporter
    }
}
