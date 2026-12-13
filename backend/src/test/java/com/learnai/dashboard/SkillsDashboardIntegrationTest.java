package com.learnai.dashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.activity.StudySource;
import com.learnai.activity.StudyTimeEntry;
import com.learnai.course.CourseContentRepository;
import com.learnai.course.CourseReading;
import com.learnai.course.CourseReadingRepository;
import com.learnai.course.CourseSection;
import com.learnai.exam.ExamAttempt;
import com.learnai.exam.ExamAttemptRepository;
import com.learnai.exam.ExamDraw;
import com.learnai.flashcard.FlashcardStateBackups;
import com.learnai.flashcard.NewCardQuota;
import com.learnai.flashcard.ReviewSession;
import com.learnai.flashcard.ReviewSessionStart;
import com.learnai.flashcard.ReviewStateRepository;
import com.learnai.progress.CourseProgress;
import com.learnai.progress.CourseProgressRepository;
import com.learnai.roadmap.ProgressStatus;
import com.learnai.support.Accounts;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.support.SharedContextIntegrationTest;
import com.learnai.user.UserRepository;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Story #63 : tableau de bord des compétences. Cours et modules validés sur le total, score moyen PAR MODULE
 * (agrégation par cours), temps d'apprentissage de la semaine (temps par section + examens + révisions, agrégé par
 * jour et origine) ; valeurs comparées à un recalcul indépendant depuis la base, et à jour juste après un examen ou
 * une séance de révision.
 */
class SkillsDashboardIntegrationTest extends SharedContextIntegrationTest {

    private static final String ZONE = "Europe/Paris";


    @Autowired
    private MockMvc mvc;

    @Autowired
    private RecordingMailer mailer;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private UserRepository users;

    @Autowired
    private CourseProgressRepository progress;

    @Autowired
    private ExamAttemptRepository attempts;

    @Autowired
    private CourseContentRepository contents;

    @Autowired
    private CourseReadingRepository readings;

    @Autowired
    private ReviewStateRepository states;

    @Autowired
    private MongoTemplate mongo;

    private String userId;
    private Cookie learner;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        progress.deleteAll();
        attempts.deleteAll();
        readings.deleteAll();
        states.deleteAll();
        mongo.remove(new Query(), StudyTimeEntry.COLLECTION);
        mongo.remove(new Query(), "study_time_clocks");
        mongo.remove(new Query(), "exam_draws");
        mongo.remove(new Query(), FlashcardStateBackups.COLLECTION);
        mongo.remove(new Query(), NewCardQuota.Counter.class);
        mongo.remove(new Query(), ReviewSession.class);
        mongo.remove(new Query(), ReviewSessionStart.class);
        MvcResult registered = Accounts.register(mvc, mailer, "skills@example.com", "secret123456");
        userId = json.readTree(registered.getResponse().getContentAsString()).at("/user/id").asText();
        learner = Sessions.cookie(Sessions.token(registered));
        dashboard(); // fuseau de l'apprenant retenu (Europe/Paris) : jours de study_time dans ce fuseau
    }

    private JsonNode dashboard() throws Exception {
        return json.readTree(mvc.perform(get("/api/dashboard").header("X-Time-Zone", ZONE).cookie(learner))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private ResultActions reportTime(String courseId, Object body) throws Exception {
        return mvc.perform(post("/api/progress/" + courseId + "/time").cookie(learner)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private static LocalDate today() {
        return LocalDate.now(ZoneId.of(ZONE));
    }

    private JsonNode moduleScore(JsonNode body, String stepId) {
        for (JsonNode m : body.get("moduleScores")) {
            if (m.get("stepId").asText().equals(stepId)) {
                return m;
            }
        }
        throw new AssertionError("no module " + stepId);
    }

    private long seconds(JsonNode body, StudySource source) {
        return body.at("/studyTime/bySource/" + source).asLong();
    }

    /** Recule l'horloge de déclaration de l'apprenant (dernière déclaration il y a {@code ago}). */
    private void lastReportedAgo(Duration ago) {
        mongo.getCollection("study_time_clocks").updateOne(new Document("_id", userId),
                new Document("$set", new Document("lastAt", Date.from(Instant.now().minus(ago)))));
    }

    @Test
    void aNewLearnerHasEveryModuleWithoutScoreAndNoTimeThisWeek() throws Exception {
        JsonNode body = dashboard();
        JsonNode modules = body.get("moduleScores");
        assertThat(modules.size()).isEqualTo(body.at("/modules/totalModules").asInt()).isPositive();
        modules.forEach(m -> {
            assertThat(m.get("averageScorePercent").isNull()).isTrue();
            assertThat(m.get("attempts").asInt()).isZero();
            assertThat(m.get("totalCourses").asInt()).isPositive();
        });
        JsonNode week = body.get("studyTime");
        assertThat(week.get("totalSeconds").asLong()).isZero();
        assertThat(week.get("days").size()).isEqualTo(7);
        assertThat(week.at("/days/0/day").asText()).isEqualTo(week.get("weekStart").asText());
        assertThat(LocalDate.parse(week.get("weekStart").asText()).getDayOfWeek().getValue()).isEqualTo(1);
        assertThat(LocalDate.parse(week.get("weekStart").asText())).isBeforeOrEqualTo(today());
        assertThat(LocalDate.parse(week.get("weekEnd").asText())).isAfterOrEqualTo(today());
    }

    /** Score moyen par module = moyenne de toutes les tentatives des cours du module, recalculée depuis la base. */
    @Test
    void theAverageScoreOfEachModuleMatchesTheDatabase() throws Exception {
        Instant now = Instant.now();
        progress.save(new CourseProgress(userId, "python-basics", ProgressStatus.VALIDATED, now));
        attempts.insert(new ExamAttempt(null, userId, "python-basics", now.minusSeconds(300), 3, 5, 60, false, List.of()));
        attempts.insert(new ExamAttempt(null, userId, "python-basics", now.minusSeconds(200), 5, 5, 100, true, List.of()));
        attempts.insert(new ExamAttempt(null, userId, "python-data-structures", now, 2, 5, 40, false, List.of()));
        attempts.insert(new ExamAttempt(null, userId, "math-linear-algebra", now, 4, 5, 80, true, List.of()));
        attempts.insert(new ExamAttempt(null, "someone-else", "python-basics", now, 0, 5, 0, false, List.of()));

        JsonNode body = dashboard();

        // Recalcul indépendant : cours de chaque module lus dans la roadmap, tentatives lues en base.
        JsonNode roadmap = json.readTree(mvc.perform(get("/api/roadmap").cookie(learner))
                .andReturn().getResponse().getContentAsString());
        List<ExamAttempt> mine = attempts.findAll().stream().filter(a -> a.userId().equals(userId)).toList();
        int checked = 0;
        for (JsonNode step : roadmap.get("steps")) {
            if (step.get("courses").isEmpty()) {
                continue;
            }
            List<String> ids = new ArrayList<>();
            step.get("courses").forEach(c -> ids.add(c.get("id").asText()));
            List<ExamAttempt> ofModule = mine.stream().filter(a -> ids.contains(a.courseId())).toList();
            JsonNode score = moduleScore(body, step.get("id").asText());
            assertThat(score.get("attempts").asInt()).isEqualTo(ofModule.size());
            assertThat(score.get("totalCourses").asInt()).isEqualTo(ids.size());
            if (ofModule.isEmpty()) {
                assertThat(score.get("averageScorePercent").isNull()).isTrue();
            } else {
                long expected = Math.round(ofModule.stream().mapToInt(ExamAttempt::scorePercent).average().orElseThrow());
                assertThat(score.get("averageScorePercent").asLong()).isEqualTo(expected);
                checked++;
            }
        }
        assertThat(checked).isEqualTo(2);
        assertThat(moduleScore(body, "python").get("averageScorePercent").asInt()).isEqualTo(67); // (60+100+40)/3
        assertThat(moduleScore(body, "python").get("passedAttempts").asInt()).isEqualTo(1);
        assertThat(moduleScore(body, "python").get("validatedCourses").asInt()).isEqualTo(1);
        assertThat(moduleScore(body, "mathematics").get("averageScorePercent").asInt()).isEqualTo(80);
        // Le résumé global vient de la même agrégation par cours : inchangé (story #29).
        assertThat(body.at("/exams/attempts").asInt()).isEqualTo(4);
        assertThat(body.at("/exams/averageScorePercent").asInt()).isEqualTo(70);
        assertThat(body.at("/exams/averageBestScorePercent").asInt()).isEqualTo(73); // (100+40+80)/3
        assertThat(body.at("/courses/validatedCourses").asInt()).isEqualTo(1);
    }

    /** Temps par section : crédité au plus du temps écoulé depuis la déclaration précédente (pas de gonflement). */
    @Test
    void theTimeSpentPerSectionIsRecordedAndNeverExceedsTheElapsedTime() throws Exception {
        reportTime("python-basics", Map.of("section", 1, "seconds", 60)).andExpect(status().isOk())
                .andExpect(jsonPath("$.creditedSeconds").value(60));
        // Déclaration immédiate suivante (autre onglet, client qui exagère) : rien de plus.
        reportTime("python-basics", Map.of("section", 1, "seconds", 300)).andExpect(status().isOk())
                .andExpect(jsonPath("$.creditedSeconds").value(0));
        lastReportedAgo(Duration.ofSeconds(90));
        MvcResult second = reportTime("python-basics", Map.of("section", 2, "seconds", 120))
                .andExpect(status().isOk()).andReturn();
        long credited = json.readTree(second.getResponse().getContentAsString()).get("creditedSeconds").asLong();
        assertThat(credited).isBetween(89L, 91L);

        StudyTimeEntry s1 = mongo.findById(StudyTimeEntry.key(userId, today().toString(), StudySource.READING,
                "python-basics", 1), StudyTimeEntry.class);
        StudyTimeEntry s2 = mongo.findById(StudyTimeEntry.key(userId, today().toString(), StudySource.READING,
                "python-basics", 2), StudyTimeEntry.class);
        assertThat(s1.seconds()).isEqualTo(60);
        assertThat(s2.seconds()).isEqualTo(credited);

        JsonNode body = dashboard();
        long stored = mongo.findAll(StudyTimeEntry.class).stream().mapToLong(StudyTimeEntry::seconds).sum();
        assertThat(body.at("/studyTime/totalSeconds").asLong()).isEqualTo(stored).isEqualTo(60 + credited);
        assertThat(seconds(body, StudySource.READING)).isEqualTo(stored);
        long todayIndex = today().toEpochDay() - LocalDate.parse(body.at("/studyTime/weekStart").asText()).toEpochDay();
        assertThat(body.at("/studyTime/days/" + todayIndex + "/seconds").asLong()).isEqualTo(stored);
    }

    /**
     * Story #157 : une tranche dont l'envoi a échoué (réseau, base indisponible) est RENVOYÉE par le navigateur avec la
     * suivante : les deux sont créditées (l'horloge n'avance que du temps crédité), un troisième envoi immédiat non.
     */
    @Test
    void storyOneFiftySevenASliceResentAfterAFailureIsStillCredited() throws Exception {
        reportTime("python-basics", Map.of("section", 1, "seconds", 60)).andExpect(status().isOk());
        lastReportedAgo(Duration.ofSeconds(130)); // tranche de -60 s perdue en route
        reportTime("python-basics", Map.of("section", 1, "seconds", 60))
                .andExpect(jsonPath("$.creditedSeconds").value(60)); // renvoyée
        reportTime("python-basics", Map.of("section", 2, "seconds", 60))
                .andExpect(jsonPath("$.creditedSeconds").value(60)); // tranche actuelle
        MvcResult extra = reportTime("python-basics", Map.of("section", 2, "seconds", 60)).andReturn();
        assertThat(json.readTree(extra.getResponse().getContentAsString()).get("creditedSeconds").asLong())
                .isLessThanOrEqualTo(11L); // au plus le temps réel écoulé
    }

    private ResultActions reportActivity(Object body) throws Exception {
        return mvc.perform(post("/api/study-time/activity").cookie(learner)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    /** Story #157 : quiz, glossaire et exercice de code déclarent leur temps actif, sous la même horloge. */
    @Test
    void storyOneFiftySevenQuizzesGlossaryAndCodeExerciseDeclareTheirTime() throws Exception {
        reportActivity(Map.of("activity", "WEEKLY_QUIZ", "seconds", 40)).andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("QUIZ")).andExpect(jsonPath("$.creditedSeconds").value(40));
        lastReportedAgo(Duration.ofSeconds(200));
        reportActivity(Map.of("activity", "REVIEW_QUIZ", "seconds", 30))
                .andExpect(jsonPath("$.creditedSeconds").value(30));
        reportActivity(Map.of("activity", "GLOSSARY", "seconds", 50))
                .andExpect(jsonPath("$.source").value("GLOSSARY")).andExpect(jsonPath("$.creditedSeconds").value(50));
        reportActivity(Map.of("activity", "CODE_EXERCISE", "seconds", 300))
                .andExpect(jsonPath("$.source").value("PRACTICE"));
        // Lecture déclarée dans un autre onglet au même moment : horloge commune, rien de plus que le temps réel.
        reportTime("python-basics", Map.of("section", 1, "seconds", 300))
                .andExpect(jsonPath("$.creditedSeconds").value(0));

        JsonNode body = dashboard();
        assertThat(seconds(body, StudySource.QUIZ)).isEqualTo(70);
        assertThat(seconds(body, StudySource.GLOSSARY)).isEqualTo(50);
        long practice = seconds(body, StudySource.PRACTICE);
        assertThat(practice).isBetween(119L, 121L); // 200 s disponibles - 30 - 50
        assertThat(body.at("/studyTime/totalSeconds").asLong()).isEqualTo(40 + 30 + 50 + practice);

        reportActivity(Map.of("activity", "CHAT", "seconds", 10)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.activity").exists());
        reportActivity(Map.of("activity", "GLOSSARY", "seconds", 301)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.seconds").exists());
        mvc.perform(post("/api/study-time/activity").contentType(MediaType.APPLICATION_JSON)
                .content("{\"activity\":\"GLOSSARY\",\"seconds\":10}")).andExpect(status().isUnauthorized());
    }

    @Test
    void invalidReportsAreRejected() throws Exception {
        reportTime("python-basics", Map.of("section", 1, "seconds", 0)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.seconds").exists());
        reportTime("python-basics", Map.of("section", 1, "seconds", 301)).andExpect(status().isBadRequest());
        reportTime("python-basics", Map.of("seconds", 10)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.section").exists());
        reportTime("python-basics", Map.of("section", 999, "seconds", 10)).andExpect(status().isNotFound());
        reportTime("no-such-course", Map.of("section", 1, "seconds", 10)).andExpect(status().isNotFound());
        // Cours verrouillé (prérequis non validés) : 403 comme sa lecture.
        reportTime("dl-neural-networks", Map.of("section", 1, "seconds", 10)).andExpect(status().isForbidden());
        mvc.perform(post("/api/progress/python-basics/time").contentType(MediaType.APPLICATION_JSON)
                .content("{\"section\":1,\"seconds\":10}")).andExpect(status().isUnauthorized());
        assertThat(mongo.findAll(StudyTimeEntry.class)).isEmpty();
    }

    /** Critère « à jour après chaque examen » : score du module et temps d'examen visibles tout de suite. */
    @Test
    void theDashboardIsUpToDateRightAfterAnExam() throws Exception {
        List<Integer> orders = contents.findById("python-basics").orElseThrow().getSections().stream()
                .map(CourseSection::order).toList();
        readings.save(new CourseReading(CourseReading.key(userId, "python-basics"), userId, "python-basics", orders,
                Instant.now()));
        JsonNode exam = json.readTree(mvc.perform(get("/api/exams/python-basics").cookie(learner))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        Map<String, String> answers = new LinkedHashMap<>();
        exam.get("questions").forEach(q -> answers.put(q.get("id").asText(),
                q.get("options") != null && !q.get("options").isEmpty()
                        ? q.at("/options/0/id").asText() : "some answer"));
        // L'apprenant a mis 5 minutes à répondre.
        mongo.updateFirst(Query.query(Criteria.where("_id").is(ExamDraw.key(userId, "python-basics"))),
                new Update().set("drawnAt", Instant.now().minus(Duration.ofMinutes(5))), ExamDraw.class);
        JsonNode result = json.readTree(mvc.perform(post("/api/exams/python-basics/attempts").cookie(learner)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("answers", answers))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        JsonNode body = dashboard();
        JsonNode python = moduleScore(body, "python");
        assertThat(python.get("attempts").asInt()).isEqualTo(1);
        assertThat(python.get("averageScorePercent").asInt()).isEqualTo(result.get("scorePercent").asInt());
        assertThat(seconds(body, StudySource.EXAM)).isBetween(299L, 301L);
        assertThat(body.at("/studyTime/totalSeconds").asLong()).isEqualTo(seconds(body, StudySource.EXAM));
    }

    /**
     * Critère « à jour après chaque révision » ; story #156 : le temps est crédité À CHAQUE NOTE (depuis l'ouverture
     * de la séance ou la note précédente), et l'enregistrement de la séance n'ajoute rien (pas de double compte).
     */
    @Test
    void theDashboardIsUpToDateRightAfterAReviewSession() throws Exception {
        progress.save(new CourseProgress(userId, "python-basics", ProgressStatus.VALIDATED, Instant.now()));
        JsonNode due = json.readTree(mvc.perform(get("/api/reviews/due").cookie(learner))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String sessionId = due.get("sessionId").asText();
        // Séance ouverte il y a 2 minutes.
        mongo.updateFirst(Query.query(Criteria.where("_id").is(sessionId)),
                new Update().set("startedAt", Instant.now().minus(Duration.ofMinutes(2))), ReviewSessionStart.class);
        assertThat(seconds(dashboard(), StudySource.REVIEW)).isZero();
        mvc.perform(post("/api/reviews/" + due.at("/cards/0/id").asText()).cookie(learner)
                .contentType(MediaType.APPLICATION_JSON).content("{\"rating\":\"GOOD\"}")).andExpect(status().isOk());
        assertThat(seconds(dashboard(), StudySource.REVIEW)).isBetween(119L, 121L);
        Map<String, Object> body = new HashMap<>();
        body.put("sessionId", sessionId);
        mvc.perform(post("/api/reviews/sessions").cookie(learner).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body))).andExpect(status().isCreated());

        JsonNode after = dashboard();
        assertThat(seconds(after, StudySource.REVIEW)).isBetween(119L, 121L);
        assertThat(after.at("/studyTime/totalSeconds").asLong()).isEqualTo(seconds(after, StudySource.REVIEW));
    }

    /**
     * Story #156 : une séance ABANDONNÉE (jamais enregistrée par POST /api/reviews/sessions) compte quand même, note
     * par note, au plus 300 s par note.
     */
    @Test
    void storyOneFiftySixAnAbandonedReviewSessionStillCounts() throws Exception {
        progress.save(new CourseProgress(userId, "python-basics", ProgressStatus.VALIDATED, Instant.now()));
        JsonNode due = json.readTree(mvc.perform(get("/api/reviews/due").cookie(learner))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String sessionId = due.get("sessionId").asText();
        mongo.updateFirst(Query.query(Criteria.where("_id").is(sessionId)),
                new Update().set("startedAt", Instant.now().minus(Duration.ofMinutes(30))), ReviewSessionStart.class);
        mvc.perform(post("/api/reviews/" + due.at("/cards/0/id").asText()).cookie(learner)
                .contentType(MediaType.APPLICATION_JSON).content("{\"rating\":\"GOOD\"}")).andExpect(status().isOk());
        assertThat(seconds(dashboard(), StudySource.REVIEW)).isEqualTo(300L); // plafond d'une note
        // 2e note 40 s après la 1re (la séance n'est jamais terminée)
        mongo.updateFirst(Query.query(Criteria.where("_id").is(sessionId)),
                new Update().set("lastRatingAt", Instant.now().minusSeconds(40)), ReviewSessionStart.class);
        mvc.perform(post("/api/reviews/" + due.at("/cards/1/id").asText()).cookie(learner)
                .contentType(MediaType.APPLICATION_JSON).content("{\"rating\":\"GOOD\"}")).andExpect(status().isOk());
        assertThat(seconds(dashboard(), StudySource.REVIEW)).isBetween(339L, 341L);
        assertThat(mongo.findById(sessionId, ReviewSessionStart.class).ratings()).isEqualTo(2);
    }

    /** Les jours hors de la semaine en cours (semaine précédente) ne comptent pas. */
    @Test
    void onlyTheCurrentWeekIsCounted() throws Exception {
        LocalDate monday = today().minusDays(today().getDayOfWeek().getValue() - 1L);
        String lastSunday = monday.minusDays(1).toString();
        mongo.insert(new StudyTimeEntry(StudyTimeEntry.key(userId, lastSunday, StudySource.READING, "python-basics", 1),
                userId, lastSunday, StudySource.READING, "python-basics", 1, 3600, Instant.now()));
        mongo.insert(new StudyTimeEntry(StudyTimeEntry.key(userId, monday.toString(), StudySource.READING,
                "python-basics", 1), userId, monday.toString(), StudySource.READING, "python-basics", 1, 600,
                Instant.now()));
        mongo.insert(new StudyTimeEntry(StudyTimeEntry.key("someone-else", monday.toString(), StudySource.READING,
                "python-basics", 1), "someone-else", monday.toString(), StudySource.READING, "python-basics", 1, 900,
                Instant.now()));
        JsonNode body = dashboard();
        assertThat(body.at("/studyTime/totalSeconds").asLong()).isEqualTo(600);
        assertThat(body.at("/studyTime/days/0/seconds").asLong()).isEqualTo(600);
    }
}
