package com.learnai.recall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.course.CourseReadingService;
import com.learnai.exam.ExamBank;
import com.learnai.exam.ExamDefinition;
import com.learnai.exam.ExamDefinition.Question;
import com.learnai.exam.RecallBank;
import com.learnai.flashcard.Flashcard;
import com.learnai.flashcard.FlashcardStateBackups;
import com.learnai.flashcard.NewCardQuota;
import com.learnai.flashcard.Rating;
import com.learnai.flashcard.ReviewState;
import com.learnai.flashcard.ReviewStateRepository;
import com.learnai.course.CourseViews;
import com.learnai.progress.CourseProgress;
import com.learnai.progress.CourseProgressRepository;
import com.learnai.roadmap.ProgressStatus;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Story #56 : question de rappel de fin de section, correction immédiate, réponse enregistrée et reportée en SM-2.
 * Story #110 : questions de la banque de RAPPEL (séparée de l'examen), options mélangées.
 * Story #28 : mini-quiz de 2 à 3 questions, hors score d'examen, que l'apprenant peut passer (choix enregistré),
 * statistiques.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SectionRecallIntegrationTest {

    private static final String COURSE = "python-basics";
    private static final String URL = "/api/courses/" + COURSE + "/sections/";

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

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
    private ReviewStateRepository states;

    @Autowired
    private SectionRecallAnswerRepository answers;

    @Autowired
    private SectionRecallSkipRepository skips;

    @Autowired
    private com.learnai.exam.ExamAttemptRepository attempts;

    @Autowired
    private MongoTemplate mongo;

    @Autowired
    private CourseReadingService readings;

    @Autowired
    private ClosedBookSessions closedBookSessions;

    private String userId;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        progress.deleteAll();
        states.deleteAll();
        answers.deleteAll();
        skips.deleteAll();
        mongo.remove(new Query(), FlashcardStateBackups.COLLECTION);
        mongo.remove(new Query(), NewCardQuota.Counter.class);
        mongo.remove(new Query(), ClosedBookSession.class);
        mongo.remove(new Query(), SectionView.class);
        MvcResult registered = Accounts.register(mvc, mailer, "recall@example.com", "secret123456");
        userId = json.readTree(registered.getResponse().getContentAsString()).at("/user/id").asText();
        token = Sessions.token(registered);
    }

    /** Première question du quiz (ordre de présentation). */
    private JsonNode question(int section) throws Exception {
        JsonNode quiz = quiz(section);
        com.fasterxml.jackson.databind.node.ObjectNode q = quiz.deepCopy();
        q.set("question", quiz.at("/questions/0"));
        return q;
    }

    private JsonNode quiz(int section) throws Exception {
        MvcResult r = mvc.perform(get(URL + section + "/recall").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk()).andReturn();
        return json.readTree(r.getResponse().getContentAsString());
    }

    private ResultActions answer(int section, String questionId, String answer) throws Exception {
        Map<String, String> body = new java.util.HashMap<>();
        body.put("questionId", questionId);
        body.put("answer", answer);
        return mvc.perform(post(URL + section + "/recall").cookie(Sessions.cookie(token))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    /** Story #125 : démarre le rappel « livre fermé » (comme le bouton de l'interface). */
    private ResultActions start(int section) throws Exception {
        return start(section, VIEW);
    }

    /** Story #126 : démarrage depuis l'onglet {@code view} (en-tête X-View-Id ; null = sans en-tête). */
    private ResultActions start(int section, String view) throws Exception {
        var request = post(URL + section + "/recall/start").cookie(Sessions.cookie(token));
        return mvc.perform(view == null ? request : request.header(CourseViews.HEADER, view));
    }

    private ResultActions display(int section) throws Exception {
        return display(section, VIEW);
    }

    /** Section affichée par l'onglet {@code view} (sauvegarde de progression, comme l'interface). */
    private ResultActions display(int section, String view) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put("/api/progress/" + COURSE).cookie(Sessions.cookie(token)).header(CourseViews.HEADER, view)
                .contentType(MediaType.APPLICATION_JSON).content("{\"section\":" + section + "}"));
    }

    /** Onglet de l'apprenant qui démarre les rappels, et un autre onglet ouvert sur le même cours. */
    private static final String VIEW = "tab-one-0001";
    private static final String OTHER_VIEW = "tab-two-0002";

    private ResultActions skip(int section, java.util.List<String> questionIds) throws Exception {
        Map<String, Object> body = new java.util.HashMap<>();
        body.put("questionIds", questionIds);
        return mvc.perform(post(URL + section + "/recall/skip").cookie(Sessions.cookie(token))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    private static java.util.List<String> ids(JsonNode quiz) {
        java.util.List<String> ids = new java.util.ArrayList<>();
        quiz.get("questions").forEach(q -> ids.add(q.get("id").asText()));
        return ids;
    }

    @Autowired
    private RecallBank recallBank;

    @Autowired
    private ExamBank examBank;

    /** Questions de rappel de la section 1 du cours (banque livrée) : un choix puis un vrai/faux. */
    private Question first(int section) {
        return recallBank.questionsOfSection(COURSE, section).get(0);
    }

    private Question second(int section) {
        return recallBank.questionsOfSection(COURSE, section).get(1);
    }

    private static String wrongOption(Question q) {
        return q.options().stream().map(ExamDefinition.Option::id).filter(id -> !id.equals(q.correctOptionId()))
                .findFirst().orElseThrow();
    }

    private static String label(Question q) {
        return q.options().stream().filter(o -> o.id().equals(q.correctOptionId())).findFirst().orElseThrow().label();
    }

    @Test
    void asksAQuestionLinkedToTheSectionWithoutItsAnswer() throws Exception {
        JsonNode q = question(1);
        assertThat(q.get("courseId").asText()).isEqualTo(COURSE);
        assertThat(q.get("section").asInt()).isEqualTo(1);
        assertThat(q.get("sectionTitle").asText()).isNotBlank();
        assertThat(q.get("answeredBefore").asBoolean()).isFalse();
        assertThat(q.get("questionsInSection").asInt()).isEqualTo(recallBank.questionsOfSection(COURSE, 1).size())
                .isGreaterThanOrEqualTo(2);
        // Première question de rappel de la section dans l'ordre de la banque, sans bonne réponse ni explication.
        assertThat(q.at("/question/id").asText()).isEqualTo(first(1).id());
        assertThat(q.at("/question/type").asText()).isEqualTo("CHOICE");
        assertThat(q.at("/question/options")).hasSize(first(1).options().size());
        assertThat(q.toString()).doesNotContain("correctOptionId").doesNotContain("explanation");
    }

    /** Story #110 : le rappel ne montre JAMAIS une question de l'examen (banque séparée). */
    @Test
    void recallQuestionsAreNeverExamQuestions() throws Exception {
        java.util.Set<String> examPrompts = new java.util.HashSet<>();
        examBank.find(COURSE).orElseThrow().questions().forEach(q -> examPrompts.add(q.prompt()));
        int sections = readings.sectionTitles(COURSE).size();
        for (int section = 1; section <= sections; section++) {
            for (int visit = 0; visit < recallBank.questionsOfSection(COURSE, section).size(); visit++) {
                JsonNode q = question(section);
                assertThat(examPrompts).doesNotContain(q.at("/question/prompt").asText());
                answer(section, q.at("/question/id").asText(), q.at("/question/options/0/id").asText())
                        .andExpect(status().isOk());
            }
        }
        // Une question d'examen rattachée à une section est refusée comme une question inconnue.
        Question exam = examBank.find(COURSE).orElseThrow().questions().stream()
                .filter(q -> q.section() != null && !q.isShortAnswer()).findFirst().orElseThrow();
        answer(exam.section(), exam.id(), exam.correctOptionId()).andExpect(status().isConflict());
    }

    /** Story #110 : options mélangées à chaque présentation, comme à l'examen. */
    @Test
    void theOptionsAreShuffledAtEachPresentation() throws Exception {
        java.util.Set<String> orders = new java.util.HashSet<>();
        for (int i = 0; i < 20; i++) {
            JsonNode q = question(1);
            assertThat(q.at("/question/id").asText()).isEqualTo(first(1).id()); // jamais répondue : même question
            StringBuilder order = new StringBuilder();
            q.at("/question/options").forEach(o -> order.append(o.get("id").asText()));
            orders.add(order.toString());
            java.util.List<String> labels = new java.util.ArrayList<>();
            q.at("/question/options").forEach(o -> labels.add(o.get("label").asText()));
            assertThat(labels).containsExactlyInAnyOrderElementsOf(first(1).options().stream().map(ExamDefinition.Option::label).toList());
        }
        assertThat(orders).as("the bank order is not always shown").hasSizeGreaterThan(1);
    }

    @Test
    void aWrongAnswerIsCorrectedImmediatelyRecordedAndScheduledForReview() throws Exception {
        Question q = first(1);
        String card = Flashcard.recallIdOf(COURSE, q.id());
        String wrong = wrongOption(q);
        answer(1, q.id(), wrong).andExpect(status().isOk())
                .andExpect(jsonPath("$.correct").value(false))
                .andExpect(jsonPath("$.givenAnswer").value(wrong))
                .andExpect(jsonPath("$.expectedAnswer").value(q.correctOptionId()))
                .andExpect(jsonPath("$.expectedLabel").value(label(q)))
                .andExpect(jsonPath("$.explanation").value(q.explanation()))
                .andExpect(jsonPath("$.review.cardId").value(card))
                .andExpect(jsonPath("$.review.scheduled").value(true))
                .andExpect(jsonPath("$.review.rating").value("AGAIN"))
                .andExpect(jsonPath("$.review.intervalDays").value(1));

        assertThat(answers.findByUserIdAndCourseIdAndSection(userId, COURSE, 1))
                .singleElement().satisfies(a -> {
                    assertThat(a.questionId()).isEqualTo(q.id());
                    assertThat(a.correct()).isFalse();
                    assertThat(a.answer()).isEqualTo(wrong);
                });
        ReviewState state = states.findById(ReviewState.key(userId, card)).orElseThrow();
        assertThat(state.lastRating()).isEqualTo(Rating.AGAIN);
        assertThat(state.repetitions()).isZero();
        assertThat(state.introducedAt()).as("does not use the daily cap of new flashcards").isNull();
    }

    @Test
    void theNextVisitAsksAnotherQuestionThenTheMissedOne() throws Exception {
        answer(1, first(1).id(), wrongOption(first(1))).andExpect(status().isOk());
        JsonNode next = question(1);
        Question tf = second(1);
        assertThat(next.at("/question/id").asText()).isEqualTo(tf.id());
        assertThat(next.at("/question/type").asText()).isEqualTo("TRUE_FALSE");
        assertThat(next.get("answeredBefore").asBoolean()).isTrue();

        start(1).andExpect(status().isOk());
        answer(1, tf.id(), tf.correctOptionId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.correct").value(true))
                .andExpect(jsonPath("$.expectedLabel").value(label(tf)))
                .andExpect(jsonPath("$.review.rating").value("GOOD"));
        // La question ratée revient avant la question réussie.
        assertThat(question(1).at("/question/id").asText()).isEqualTo(first(1).id());
    }

    @Test
    void aCorrectAnswerFeedsTheFlashcardOnceTheCourseIsValidated() throws Exception {
        Question q = first(1);
        String card = Flashcard.recallIdOf(COURSE, q.id());
        start(1).andExpect(status().isOk());
        answer(1, q.id(), q.correctOptionId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.correct").value(true))
                .andExpect(jsonPath("$.closedBook").value(true))
                .andExpect(jsonPath("$.review.intervalDays").value(1));
        ReviewState state = states.findById(ReviewState.key(userId, card)).orElseThrow();
        assertThat(state.repetitions()).isEqualTo(1);
        assertThat(state.dueAt()).isAfter(Instant.now());

        // Une 2e bonne réponse avant l'échéance ne change pas la programmation.
        answer(1, q.id(), q.correctOptionId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.review.scheduled").value(false));
        assertThat(states.findById(state.id()).orElseThrow().reviews()).isEqualTo(1);

        // Cours validé : la carte de rappel entre dans le paquet DÉJÀ programmée (pas nouvelle, pas due aujourd'hui).
        progress.save(new CourseProgress(userId, COURSE, ProgressStatus.VALIDATED, Instant.now()));
        JsonNode due = json.readTree(mvc.perform(get("/api/reviews/due").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        java.util.List<String> ids = new java.util.ArrayList<>();
        due.get("cards").forEach(c -> ids.add(c.get("id").asText()));
        assertThat(ids).doesNotContain(card)
                .as("the other recall cards of the course are in the deck").contains(Flashcard.recallIdOf(COURSE, second(1).id()));
    }

    /**
     * Story #125 : le serveur vérifie le « livre fermé » : rappel démarré et section non réaffichée depuis (même
     * dans un autre onglet). Une réponse juste « livre ouvert » est corrigée et enregistrée mais n'avance pas la
     * flashcard ; une erreur est toujours reportée.
     */
    @Test
    void aCorrectAnswerOnlyCountsAsRecalledWhenTheSectionStayedHidden() throws Exception {
        Question q = first(1);
        String card = Flashcard.recallIdOf(COURSE, q.id());
        display(1).andExpect(status().isOk()); // lue AVANT le rappel : sans effet
        // Jamais démarré : livre ouvert.
        answer(1, q.id(), q.correctOptionId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.correct").value(true))
                .andExpect(jsonPath("$.closedBook").value(false))
                .andExpect(jsonPath("$.review.scheduled").value(false));
        assertThat(states.findById(ReviewState.key(userId, card))).isEmpty();

        // Démarré puis la section est réaffichée (autre onglet) : livre ouvert.
        start(1).andExpect(status().isOk()).andExpect(jsonPath("$.section").value(1))
                .andExpect(jsonPath("$.startedAt").isNotEmpty());
        display(2).andExpect(status().isOk()); // une AUTRE section ne compte pas
        assertThat(mongo.findById(ClosedBookSession.key(userId, COURSE, 1), ClosedBookSession.class).exposedAt())
                .isNull();
        display(1).andExpect(status().isOk());
        answer(1, q.id(), q.correctOptionId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.closedBook").value(false))
                .andExpect(jsonPath("$.review.scheduled").value(false));
        assertThat(states.findById(ReviewState.key(userId, card))).isEmpty();
        // Une erreur « livre ouvert » reste reportée.
        answer(1, q.id(), wrongOption(q)).andExpect(status().isOk())
                .andExpect(jsonPath("$.closedBook").value(false))
                .andExpect(jsonPath("$.review.rating").value("AGAIN"));

        // Redémarré, section restée masquée : livre fermé, la carte avance.
        states.deleteAll();
        start(1).andExpect(status().isOk());
        answer(1, q.id(), q.correctOptionId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.closedBook").value(true))
                .andExpect(jsonPath("$.review.rating").value("GOOD"));
        assertThat(answers.findByUserIdAndCourseIdAndSection(userId, COURSE, 1))
                .extracting(SectionRecallAnswer::closedBook).containsExactly(false, false, false, true);
        // Section inconnue : 404, rien démarré.
        start(99).andExpect(status().isNotFound());
    }

    /**
     * Story #126 : le contenu lu DIRECTEMENT par l'API (cours complet ou points clés) après le démarrage rend le
     * rappel « livre ouvert », sans passer par la sauvegarde de progression.
     */
    @Test
    void readingTheCourseThroughTheApiAfterStartingOpensTheBook() throws Exception {
        Question q = first(1);
        for (String route : java.util.List.of("/api/courses/" + COURSE, "/api/courses/" + COURSE + "/takeaways")) {
            states.deleteAll();
            start(1).andExpect(status().isOk()).andExpect(jsonPath("$.closedBook").value(true));
            mvc.perform(get(route).cookie(Sessions.cookie(token))).andExpect(status().isOk());
            answer(1, q.id(), q.correctOptionId()).andExpect(status().isOk())
                    .andExpect(jsonPath("$.correct").value(true))
                    .andExpect(jsonPath("$.closedBook").value(false))
                    .andExpect(jsonPath("$.review.scheduled").value(false));
        }
        // Lu AVANT le démarrage : sans effet.
        mvc.perform(get("/api/courses/" + COURSE).cookie(Sessions.cookie(token))).andExpect(status().isOk());
        start(1).andExpect(status().isOk());
        answer(1, q.id(), q.correctOptionId()).andExpect(jsonPath("$.closedBook").value(true));
    }

    /**
     * Story #126 : la section déjà ouverte dans un AUTRE onglet au démarrage => « livre ouvert » (signalé par
     * {@code openElsewhere}) ; l'autre onglet passé à une autre section ou fermé (DELETE view) => « livre fermé ».
     * Sans identifiant d'onglet, le démarrage ne compte jamais « livre fermé ».
     */
    @Test
    void aSectionAlreadyOpenInAnotherTabOpensTheBook() throws Exception {
        Question q = first(1);
        display(1, VIEW).andExpect(status().isOk());
        display(1, OTHER_VIEW).andExpect(status().isOk());
        start(1).andExpect(status().isOk())
                .andExpect(jsonPath("$.closedBook").value(false))
                .andExpect(jsonPath("$.openElsewhere").value(true));
        answer(1, q.id(), q.correctOptionId()).andExpect(status().isOk())
                .andExpect(jsonPath("$.closedBook").value(false))
                .andExpect(jsonPath("$.review.scheduled").value(false));

        // L'autre onglet passe à la section 2 : la section 1 n'y est plus affichée.
        display(2, OTHER_VIEW).andExpect(status().isOk());
        start(1).andExpect(status().isOk())
                .andExpect(jsonPath("$.closedBook").value(true))
                .andExpect(jsonPath("$.openElsewhere").value(false));

        // Revient sur la section 1, puis quitte le cours (onglet fermé).
        display(1, OTHER_VIEW).andExpect(status().isOk());
        start(1).andExpect(jsonPath("$.openElsewhere").value(true));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/api/courses/" + COURSE + "/view").cookie(Sessions.cookie(token))
                        .header(CourseViews.HEADER, OTHER_VIEW))
                .andExpect(status().isNoContent());
        start(1).andExpect(jsonPath("$.closedBook").value(true)).andExpect(jsonPath("$.openElsewhere").value(false));
        answer(1, q.id(), q.correctOptionId()).andExpect(jsonPath("$.closedBook").value(true))
                .andExpect(jsonPath("$.review.rating").value("GOOD"));

        // Onglet inconnu (pas d'en-tête, ou invalide) : jamais « livre fermé ».
        start(1, null).andExpect(status().isOk()).andExpect(jsonPath("$.closedBook").value(false))
                .andExpect(jsonPath("$.openElsewhere").value(false));
        start(1, "bad id!").andExpect(jsonPath("$.closedBook").value(false));
        // Un onglet vu il y a plus d'une heure ne compte plus.
        display(1, OTHER_VIEW).andExpect(status().isOk());
        mongo.updateMulti(new Query(), new org.springframework.data.mongodb.core.query.Update()
                .set("displayedAt", Instant.now().minus(ClosedBookSessions.MAX_AGE).minusSeconds(60))
                .set("seenAt", Instant.now().minus(ClosedBookSessions.MAX_AGE).minusSeconds(60)), SectionView.class);
        start(1).andExpect(jsonPath("$.closedBook").value(true));
    }

    /**
     * Story #138 : un onglet fermé SANS signal de départ (pas de DELETE view) cesse de compter dès qu'il n'a plus
     * donné signe de vie depuis {@link ClosedBookSessions#VIEW_LIVENESS}, au lieu d'une heure ; un onglet encore
     * ouvert envoie un battement ({@code PUT view}) qui le garde « ouvert », sans exposer le rappel en cours.
     */
    @Test
    void aTabClosedWithoutLeavingStopsCountingAfterAFewMissedHeartbeats() throws Exception {
        display(1, OTHER_VIEW).andExpect(status().isOk());
        start(1).andExpect(jsonPath("$.openElsewhere").value(true));

        // Dernier signe de vie il y a plus de VIEW_LIVENESS (onglet tué) : « livre fermé » possible.
        ageViews(ClosedBookSessions.VIEW_LIVENESS.plusSeconds(1));
        start(1).andExpect(jsonPath("$.closedBook").value(true)).andExpect(jsonPath("$.openElsewhere").value(false));

        // Onglet toujours ouvert : son battement le compte de nouveau, et n'expose pas le rappel démarré ici.
        heartbeat(OTHER_VIEW, "{\"section\":1}").andExpect(status().isNoContent());
        assertThat(closedBookSessions.closedBook(userId, COURSE, 1)).isTrue();
        start(1).andExpect(jsonPath("$.openElsewhere").value(true));

        // Vu il y a un peu moins de VIEW_LIVENESS : compte encore.
        ageViews(ClosedBookSessions.VIEW_LIVENESS.minusSeconds(30));
        start(1).andExpect(jsonPath("$.openElsewhere").value(true));

        // Battement d'un onglet passé du cache de navigation (vue supprimée au départ) : la vue est recréée.
        mongo.remove(new Query(), SectionView.class);
        heartbeat(OTHER_VIEW, "{\"section\":2}").andExpect(status().isNoContent());
        SectionView recreated = mongo.findById(SectionView.key(userId, COURSE, OTHER_VIEW), SectionView.class);
        assertThat(recreated).isNotNull();
        assertThat(recreated.section()).isEqualTo(2);
        assertThat(recreated.viewId()).isEqualTo(OTHER_VIEW);
        start(1).andExpect(jsonPath("$.openElsewhere").value(false));
        start(2).andExpect(jsonPath("$.openElsewhere").value(true));

        // Section invalide => 400 ; sans identifiant d'onglet valide => rien.
        heartbeat(OTHER_VIEW, "{\"section\":0}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.section").exists());
        heartbeat(OTHER_VIEW, "{}").andExpect(status().isBadRequest());
        mongo.remove(new Query(), SectionView.class);
        heartbeat("bad id!", "{\"section\":1}").andExpect(status().isNoContent());
        assertThat(mongo.count(new Query(), SectionView.class)).isZero();
    }

    private void ageViews(java.time.Duration age) {
        Instant then = Instant.now().minus(age);
        mongo.updateMulti(new Query(), new org.springframework.data.mongodb.core.query.Update()
                .set("displayedAt", then).set("seenAt", then), SectionView.class);
    }

    private org.springframework.test.web.servlet.ResultActions heartbeat(String view, String body) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .put("/api/courses/" + COURSE + "/view").cookie(Sessions.cookie(token))
                .header(CourseViews.HEADER, view).contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content(body));
    }

    @Test
    void theViewIdIsValidatedPurely() {
        assertThat(CourseViews.normalize("tab-one-0001")).isEqualTo("tab-one-0001");
        assertThat(CourseViews.normalize("short")).isNull();
        assertThat(CourseViews.normalize("bad id!!")).isNull();
        assertThat(CourseViews.normalize(null)).isNull();
        assertThat(CourseViews.normalize("x".repeat(65))).isNull();
    }

    @Test
    void theClosedBookRuleIsPure() {
        Instant t = Instant.parse("2026-12-01T10:00:00Z");
        ClosedBookSession hidden = new ClosedBookSession("k", "u", "c", 1, t, null, t.plusSeconds(7200));
        java.time.Duration hour = java.time.Duration.ofHours(1);
        assertThat(ClosedBookSession.closedBookAt(hidden, t.plusSeconds(60), hour)).isTrue();
        assertThat(ClosedBookSession.closedBookAt(hidden, t.minusSeconds(1), hour)).isFalse();
        assertThat(ClosedBookSession.closedBookAt(hidden, t.plusSeconds(3601), hour)).isFalse();
        assertThat(ClosedBookSession.closedBookAt(null, t, hour)).isFalse();
        ClosedBookSession exposed = new ClosedBookSession("k", "u", "c", 1, t, t.plusSeconds(5), t.plusSeconds(7200));
        assertThat(ClosedBookSession.closedBookAt(exposed, t.plusSeconds(60), hour)).isFalse();
    }

    @Test
    void invalidAnswersAreRefused() throws Exception {
        Question q = first(1);
        answer(1, q.id(), "").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid recall answer."))
                .andExpect(jsonPath("$.errors.answer").exists());
        answer(1, q.id(), "z").andExpect(status().isBadRequest());
        answer(1, null, "a").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.questionId").exists());
        // Question d'une autre section (ou disparue de la banque) : 409.
        answer(2, q.id(), q.correctOptionId()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("This recall question is no longer current, please reload it."));
        assertThat(answers.count()).isZero();
        assertThat(states.count()).isZero();
    }

    /** Story #28 : 2 à 3 questions par section, sans réponses, hors score d'examen. */
    @Test
    void everySectionAsksAQuizOfTwoToThreeQuestionsThatNeverCountsTowardsTheExam() throws Exception {
        int sections = readings.sectionTitles(COURSE).size();
        for (int section = 1; section <= sections; section++) {
            JsonNode quiz = quiz(section);
            assertThat(quiz.get("questions").size()).isBetween(SectionRecallService.QUIZ_MIN_QUESTIONS,
                    SectionRecallService.QUIZ_MAX_QUESTIONS);
            assertThat(ids(quiz)).doesNotHaveDuplicates();
            assertThat(quiz.get("countsTowardsExam").asBoolean()).isFalse();
            assertThat(quiz.toString()).doesNotContain("correctOptionId").doesNotContain("explanation");
        }
        JsonNode quiz = quiz(1);
        for (JsonNode q : quiz.get("questions")) {
            answer(1, q.get("id").asText(), q.at("/options/0/id").asText()).andExpect(status().isOk());
        }
        assertThat(attempts.count()).as("no exam attempt is recorded").isZero();
        mvc.perform(get("/api/exams/" + COURSE + "/attempts").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.attempts").value(0));
    }

    /** Story #28 : passer le quiz est permis et enregistré ; sans effet sur la répétition espacée. */
    @Test
    void skippingTheQuizIsRecorded() throws Exception {
        JsonNode quiz = quiz(1);
        assertThat(quiz.get("skippedBefore").asBoolean()).isFalse();
        // Une question répondue, l'autre passée.
        java.util.List<String> ids = ids(quiz);
        // Livre fermé : la réponse est programmée qu'elle soit juste ou fausse (options mélangées au hasard).
        start(1).andExpect(status().isOk());
        answer(1, ids.get(0), quiz.at("/questions/0/options/0/id").asText()).andExpect(status().isOk());
        skip(1, ids.subList(1, ids.size())).andExpect(status().isOk())
                .andExpect(jsonPath("$.section").value(1))
                .andExpect(jsonPath("$.skippedQuestionIds[0]").value(ids.get(1)))
                .andExpect(jsonPath("$.skippedAt").exists());

        assertThat(skips.findByUserIdAndCourseId(userId, COURSE)).singleElement().satisfies(s -> {
            assertThat(s.section()).isEqualTo(1);
            assertThat(s.questionIds()).containsExactlyElementsOf(ids.subList(1, ids.size()));
        });
        assertThat(states.count()).as("only the answered question is scheduled").isEqualTo(1);
        assertThat(quiz(1).get("skippedBefore").asBoolean()).isTrue();
        assertThat(quiz(2).get("skippedBefore").asBoolean()).isFalse();

        // Statistiques du cours.
        mvc.perform(get("/api/courses/" + COURSE + "/recall/stats").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.courseId").value(COURSE))
                .andExpect(jsonPath("$.sections.length()").value(readings.sectionTitles(COURSE).size()))
                .andExpect(jsonPath("$.sections[0].section").value(1))
                .andExpect(jsonPath("$.sections[0].answered").value(1))
                .andExpect(jsonPath("$.sections[0].skippedQuestions").value(ids.size() - 1))
                .andExpect(jsonPath("$.sections[0].skippedQuizzes").value(1))
                .andExpect(jsonPath("$.sections[1].answered").value(0))
                .andExpect(jsonPath("$.sections[1].accuracyPercent").doesNotExist())
                .andExpect(jsonPath("$.totals.answered").value(1))
                .andExpect(jsonPath("$.totals.skippedQuizzes").value(1));
    }

    @Test
    void invalidSkipsAreRefused() throws Exception {
        skip(1, java.util.List.of()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.questionIds").exists());
        mvc.perform(post(URL + "1/recall/skip").cookie(Sessions.cookie(token)).contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().isBadRequest());
        skip(2, java.util.List.of(first(1).id())).andExpect(status().isConflict());
        skip(99, java.util.List.of(first(1).id())).andExpect(status().isNotFound());
        mvc.perform(post("/api/courses/ml-fundamentals/sections/1/recall/skip").cookie(Sessions.cookie(token))
                .contentType(MediaType.APPLICATION_JSON).content("{\"questionIds\":[\"x\"]}"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/courses/ml-fundamentals/recall/stats").cookie(Sessions.cookie(token)))
                .andExpect(status().isForbidden());
        assertThat(skips.count()).isZero();
    }

    @Test
    void accessIsCheckedLikeTheCourse() throws Exception {
        mvc.perform(get(URL + "99/recall").cookie(Sessions.cookie(token))).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Section not found."));
        mvc.perform(get("/api/courses/unknown/sections/1/recall").cookie(Sessions.cookie(token)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/courses/ml-fundamentals/sections/1/recall").cookie(Sessions.cookie(token)))
                .andExpect(status().isForbidden());
        mvc.perform(get(URL + "1/recall")).andExpect(status().isUnauthorized());
    }
}
