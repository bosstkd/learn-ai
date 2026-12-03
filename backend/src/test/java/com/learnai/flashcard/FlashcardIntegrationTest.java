package com.learnai.flashcard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.exam.ExamCatalog;
import com.learnai.progress.CourseProgress;
import com.learnai.progress.CourseProgressRepository;
import com.learnai.roadmap.ProgressStatus;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/** Story #24 : paquet déduit des cours validés, session du jour, auto-évaluation SM-2, compteur du tableau de bord. */
@SpringBootTest
@AutoConfigureMockMvc
class FlashcardIntegrationTest {

    private static final String COURSE = "python-basics";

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
    private FlashcardRepository cards;

    @Autowired
    private FlashcardSeeder seeder;

    @Autowired
    private ExamCatalog exams;

    @Autowired
    private FlashcardService service;

    @Autowired
    private com.learnai.user.LearnerTimeZones timeZones;

    @Autowired
    private org.springframework.data.mongodb.core.MongoTemplate mongo;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private org.springframework.core.io.support.ResourcePatternResolver resolver;

    private String userId;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        progress.deleteAll();
        states.deleteAll();
        MvcResult registered = Accounts.register(mvc, mailer, "flash@example.com", "secret123456");
        userId = json.readTree(registered.getResponse().getContentAsString()).at("/user/id").asText();
        token = Sessions.token(registered);
    }

    private void validate(String courseId) {
        progress.save(new CourseProgress(userId, courseId, ProgressStatus.VALIDATED, Instant.now()));
    }

    private JsonNode due() throws Exception {
        MvcResult r = mvc.perform(get("/api/reviews/due").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk()).andReturn();
        return json.readTree(r.getResponse().getContentAsString());
    }

    private int dashboardCount() throws Exception {
        MvcResult r = mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk()).andReturn();
        return json.readTree(r.getResponse().getContentAsString()).get("flashcardsDue").asInt();
    }

    private ResultActions rate(String cardId, String rating) throws Exception {
        return mvc.perform(post("/api/reviews/" + cardId).cookie(Sessions.cookie(token))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("rating", rating))));
    }

    @Test
    void everyExamQuestionIsSeededAsAFlashcardIdempotently() {
        int questions = exams.all().values().stream().mapToInt(e -> e.questions().size()).sum();
        assertThat(cards.count()).isEqualTo(questions);
        assertThat(seeder.load()).isZero();
        Flashcard card = cards.findById(Flashcard.idOf(COURSE, "types")).orElseThrow();
        assertThat(card.back()).isEqualTo("float");
    }

    @Test
    void theDeckIsEmptyUntilACourseIsValidated() throws Exception {
        JsonNode session = due();
        assertThat(session.get("dueCount").asInt()).isZero();
        assertThat(session.get("cards")).isEmpty();
        assertThat(dashboardCount()).isZero();
        rate(Flashcard.idOf(COURSE, "types"), "GOOD").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Validate this course to add its flashcards to your deck."));
    }

    @Test
    void validatingACourseAddsItsFlashcardsAndARatingSchedulesTheNextReview() throws Exception {
        validate(COURSE);
        int bank = exams.find(COURSE).orElseThrow().questions().size();
        JsonNode session = due();
        assertThat(session.get("roadmapId").asText()).isEqualTo("ai-engineer");
        assertThat(session.get("dueCount").asInt()).isEqualTo(bank);
        assertThat(session.get("newCount").asInt()).isEqualTo(bank);
        JsonNode first = session.get("cards").get(0);
        assertThat(first.get("courseId").asText()).isEqualTo(COURSE);
        assertThat(first.get("courseTitle").asText()).isNotBlank();
        assertThat(first.get("isNew").asBoolean()).isTrue();
        assertThat(first.get("nextIntervals").get("GOOD").asInt()).isEqualTo(1);
        assertThat(dashboardCount()).isEqualTo(bank);

        String cardId = first.get("id").asText();
        Instant before = Instant.now();
        rate(cardId, "good").andExpect(status().isOk())
                .andExpect(jsonPath("$.rating").value("GOOD"))
                .andExpect(jsonPath("$.repetitions").value(1))
                .andExpect(jsonPath("$.intervalDays").value(1))
                .andExpect(jsonPath("$.easeFactor").value(2.5));
        ReviewState stored = states.findById(ReviewState.key(userId, cardId)).orElseThrow();
        LocalDate tomorrow = before.atZone(ZoneOffset.UTC).toLocalDate().plusDays(1);
        assertThat(stored.dueAt()).isIn(tomorrow.atStartOfDay(ZoneOffset.UTC).toInstant(),
                tomorrow.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant()); // minuit franchi pendant le test
        assertThat(stored.reviews()).isEqualTo(1);

        // Seules les cartes dont la date est atteinte sont présentées.
        assertThat(due().get("dueCount").asInt()).isEqualTo(bank - 1);
        assertThat(dashboardCount()).isEqualTo(bank - 1);
        rate(cardId, "EASY").andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("This flashcard is not due yet."));

        // Échéance atteinte : la carte revient, en tête de session, avec son état SM-2.
        states.save(new ReviewState(stored.id(), userId, cardId, COURSE, stored.repetitions(), stored.intervalDays(),
                stored.easeFactor(), Instant.now().minus(Duration.ofMinutes(1)), stored.lastReviewedAt(),
                stored.lastRating(), stored.reviews()));
        JsonNode again = due();
        assertThat(again.get("dueCount").asInt()).isEqualTo(bank);
        assertThat(again.get("cards").get(0).get("id").asText()).isEqualTo(cardId);
        assertThat(again.get("cards").get(0).get("isNew").asBoolean()).isFalse();
        assertThat(again.get("cards").get(0).get("state").get("repetitions").asInt()).isEqualTo(1);
        assertThat(again.get("cards").get(0).get("nextIntervals").get("GOOD").asInt()).isEqualTo(6);
        rate(cardId, "GOOD").andExpect(status().isOk()).andExpect(jsonPath("$.intervalDays").value(6))
                .andExpect(jsonPath("$.repetitions").value(2));
        assertThat(states.findById(stored.id()).orElseThrow().reviews()).isEqualTo(2);
        rate(cardId, "AGAIN").andExpect(status().isConflict());
    }

    @Test
    void invalidRequestsAreRejected() throws Exception {
        validate(COURSE);
        rate(Flashcard.idOf(COURSE, "types"), "perfect").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid rating."))
                .andExpect(jsonPath("$.errors.rating").value(InvalidRatingException.FIELD_MESSAGE));
        mvc.perform(post("/api/reviews/" + Flashcard.idOf(COURSE, "types")).cookie(Sessions.cookie(token)))
                .andExpect(status().isBadRequest());
        rate("python-basics:nope", "GOOD").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Flashcard not found."));
        mvc.perform(get("/api/reviews/due").param("roadmapId", "unknown").cookie(Sessions.cookie(token)))
                .andExpect(status().isNotFound());
        assertThat(states.count()).isZero();
    }

    @Test
    void reviewsRequireASession() throws Exception {
        mvc.perform(get("/api/reviews/due")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/reviews/" + Flashcard.idOf(COURSE, "types")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rating\":\"GOOD\"}")).andExpect(status().isUnauthorized());
    }

    @Test
    void eachLearnerHasTheirOwnSchedule() throws Exception {
        validate(COURSE);
        String cardId = due().get("cards").get(0).get("id").asText();
        rate(cardId, "GOOD").andExpect(status().isOk());
        String otherToken = Sessions.token(Accounts.register(mvc, mailer, "other@example.com", "secret123456"));
        String otherId = users.findByEmail("other@example.com").orElseThrow().getId();
        progress.save(new CourseProgress(otherId, COURSE, ProgressStatus.VALIDATED, Instant.now()));
        MvcResult r = mvc.perform(get("/api/reviews/due").cookie(Sessions.cookie(otherToken)))
                .andExpect(status().isOk()).andReturn();
        JsonNode other = json.readTree(r.getResponse().getContentAsString());
        assertThat(other.get("newCount").asInt()).isEqualTo(other.get("dueCount").asInt());
        assertThat(other.get("cards").get(0).get("id").asText()).isEqualTo(cardId);
    }

    /** Révisions simultanées de la même carte (double clic, deux onglets) : une seule est comptée, les autres = 409. */
    @Test
    void concurrentReviewsOfTheSameCardCountOnce() throws Exception {
        validate(COURSE);
        String cardId = Flashcard.idOf(COURSE, "types");
        assertThat(concurrentReviews(service, userId, cardId)).isEqualTo(1); // nouvelle carte : insertion (clé unique)
        ReviewState stored = states.findById(ReviewState.key(userId, cardId)).orElseThrow();
        states.save(new ReviewState(stored.id(), userId, cardId, COURSE, stored.repetitions(), stored.intervalDays(),
                stored.easeFactor(), Instant.now().minusSeconds(60), stored.lastReviewedAt(), stored.lastRating(),
                stored.reviews()));
        assertThat(concurrentReviews(service, userId, cardId)).isEqualTo(1); // carte due : remplacement conditionnel
        ReviewState after = states.findById(stored.id()).orElseThrow();
        assertThat(after.reviews()).isEqualTo(2);
        assertThat(after.repetitions()).isEqualTo(2);
    }

    /** Huit révisions GOOD simultanées de la carte ; renvoie le nombre de révisions acceptées. */
    static int concurrentReviews(FlashcardService service, String userId, String cardId) throws Exception {
        int threads = 8;
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(threads);
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        try {
            java.util.List<java.util.concurrent.Future<Boolean>> results = new java.util.ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    try {
                        service.review(userId, cardId, "GOOD");
                        return true;
                    } catch (FlashcardNotDueException e) {
                        return false;
                    }
                }));
            }
            start.countDown();
            int ok = 0;
            for (java.util.concurrent.Future<Boolean> r : results) {
                ok += r.get() ? 1 : 0;
            }
            return ok;
        } finally {
            pool.shutdownNow();
        }
    }

    // --- Story #94 : répétition le jour même (SM-2 d'origine) ---

    @Test
    void cardsRatedBelowGoodComeBackInTheSameSessionWithoutChangingTheirSchedule() throws Exception {
        validate(COURSE);
        int bank = exams.find(COURSE).orElseThrow().questions().size();
        String cardId = due().get("cards").get(0).get("id").asText();
        rate(cardId, "AGAIN").andExpect(status().isOk())
                .andExpect(jsonPath("$.repeatToday").value(true))
                .andExpect(jsonPath("$.intervalDays").value(1))
                .andExpect(jsonPath("$.card.id").value(cardId))
                .andExpect(jsonPath("$.card.repeat").value(true))
                .andExpect(jsonPath("$.card.isNew").value(false))
                .andExpect(jsonPath("$.card.nextIntervals.AGAIN").value(0))
                .andExpect(jsonPath("$.card.nextIntervals.GOOD").value(1));
        ReviewState first = states.findById(ReviewState.key(userId, cardId)).orElseThrow();
        assertThat(first.repeatUntil()).isEqualTo(first.dueAt()); // AGAIN : demain minuit dans les deux cas

        // Toujours dans la séance du jour, APRÈS les autres cartes.
        JsonNode session = due();
        assertThat(session.get("dueCount").asInt()).isEqualTo(bank);
        JsonNode last = session.get("cards").get(bank - 1);
        assertThat(last.get("id").asText()).isEqualTo(cardId);
        assertThat(last.get("repeat").asBoolean()).isTrue();
        assertThat(dashboardCount()).isEqualTo(bank);

        // HARD pendant la répétition : encore une fois ; l'état SM-2 ne bouge pas.
        rate(cardId, "HARD").andExpect(status().isOk()).andExpect(jsonPath("$.repeatToday").value(true))
                .andExpect(jsonPath("$.repetitions").value(0)).andExpect(jsonPath("$.easeFactor").value(1.96));
        // GOOD termine la répétition sans changer l'échéance ni le facteur.
        rate(cardId, "GOOD").andExpect(status().isOk()).andExpect(jsonPath("$.repeatToday").value(false))
                .andExpect(jsonPath("$.card").doesNotExist())
                .andExpect(jsonPath("$.repetitions").value(0)).andExpect(jsonPath("$.easeFactor").value(1.96));
        ReviewState done = states.findById(ReviewState.key(userId, cardId)).orElseThrow();
        assertThat(done.dueAt()).isEqualTo(first.dueAt());
        assertThat(done.repeatUntil()).isNull();
        assertThat(done.reviews()).isEqualTo(3);
        assertThat(due().get("dueCount").asInt()).isEqualTo(bank - 1);
        rate(cardId, "AGAIN").andExpect(status().isConflict());

        // HARD sur une révision programmée : intervalle SM-2 normal ET répétition du jour.
        String second = due().get("cards").get(0).get("id").asText();
        rate(second, "HARD").andExpect(status().isOk()).andExpect(jsonPath("$.repeatToday").value(true))
                .andExpect(jsonPath("$.repetitions").value(1));
        rate(second, "EASY").andExpect(status().isOk()).andExpect(jsonPath("$.repeatToday").value(false));
    }

    // --- Story #94 : « jour » dans le fuseau de l'apprenant ---

    private ResultActions rateIn(String zone, String cardId, String rating) throws Exception {
        return mvc.perform(post("/api/reviews/" + cardId).cookie(Sessions.cookie(token)).header("X-Time-Zone", zone)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("rating", rating))));
    }

    @Test
    void theReviewDayFollowsTheTimeZoneOfTheLearner() throws Exception {
        validate(COURSE);
        String cardId = due().get("cards").get(0).get("id").asText();
        String zone = "Pacific/Kiritimati"; // UTC+14 : jamais le même jour calendaire que UTC à certaines heures
        Instant before = Instant.now();
        rateIn(zone, cardId, "GOOD").andExpect(status().isOk());
        ReviewState stored = states.findById(ReviewState.key(userId, cardId)).orElseThrow();
        java.time.ZoneId kiritimati = java.time.ZoneId.of(zone);
        LocalDate tomorrow = before.atZone(kiritimati).toLocalDate().plusDays(1);
        assertThat(stored.dueAt()).isIn(tomorrow.atStartOfDay(kiritimati).toInstant(),
                tomorrow.plusDays(1).atStartOfDay(kiritimati).toInstant());
        // Le fuseau est retenu pour l'apprenant (tableau de bord, requêtes sans en-tête) ; les autres gardent UTC.
        assertThat(users.findById(userId).orElseThrow().getTimeZone()).isEqualTo(zone);
        assertThat(timeZones.zoneOf(userId)).isEqualTo(kiritimati);
        Accounts.register(mvc, mailer, "utc@example.com", "secret123456");
        String otherId = users.findByEmail("utc@example.com").orElseThrow().getId();
        assertThat(timeZones.zoneOf(otherId)).isEqualTo(java.time.ZoneId.of("UTC"));
        assertThat(users.findById(otherId).orElseThrow().getTimeZone()).isNull();

        // Fuseau inconnu : 400 sans rien écrire.
        long reviews = states.count();
        rateIn("Mars/Olympus", due().get("cards").get(0).get("id").asText(), "GOOD")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid time zone."))
                .andExpect(jsonPath("$.errors.timeZone").isNotEmpty());
        mvc.perform(get("/api/reviews/due").header("X-Time-Zone", "+02:00").cookie(Sessions.cookie(token)))
                .andExpect(status().isBadRequest());
        assertThat(states.count()).isEqualTo(reviews);
        assertThat(users.findById(userId).orElseThrow().getTimeZone()).isEqualTo(zone);
    }

    @Test
    void theDailyLimitOfNewCardsStartsAtMidnightInTheZoneOfTheLearner() throws Exception {
        validate(COURSE);
        String cardId = due().get("cards").get(0).get("id").asText();
        rate(cardId, "GOOD").andExpect(status().isOk());
        // Introduite il y a 30 heures : hier partout ; aujourd'hui dans aucun fuseau.
        mongo.updateMulti(new org.springframework.data.mongodb.core.query.Query(),
                new org.springframework.data.mongodb.core.query.Update().set("introducedAt",
                        Instant.now().minus(Duration.ofHours(30))), ReviewState.class);
        for (String zone : java.util.List.of("UTC", "Pacific/Kiritimati", "Pacific/Pago_Pago")) {
            MvcResult r = mvc.perform(get("/api/reviews/due").header("X-Time-Zone", zone)
                    .cookie(Sessions.cookie(token))).andExpect(status().isOk()).andReturn();
            JsonNode session = json.readTree(r.getResponse().getContentAsString());
            assertThat(session.get("newCount").asInt()).as(zone)
                    .isEqualTo(exams.find(COURSE).orElseThrow().questions().size() - 1);
        }
        // Le GET ne retient pas le fuseau (aucune écriture) : seule une révision le fait.
        assertThat(users.findById(userId).orElseThrow().getTimeZone()).isNull();
    }

    // --- Plafond de nouvelles cartes par jour (dette « pas de plafond ») ---

    @Test
    void aPlacementThatValidatesManyCoursesOnlyAddsTheDailyNumberOfNewCards() throws Exception {
        for (String course : java.util.List.of("python-basics", "python-data-structures", "python-oop-and-modules")) {
            validate(course);
        }
        int all = java.util.stream.Stream.of("python-basics", "python-data-structures", "python-oop-and-modules")
                .mapToInt(c -> exams.find(c).orElseThrow().questions().size()).sum();
        assertThat(all).isGreaterThan(20);
        JsonNode session = due();
        assertThat(session.get("newPerDay").asInt()).isEqualTo(20);
        assertThat(session.get("dueCount").asInt()).isEqualTo(20);
        assertThat(session.get("newCount").asInt()).isEqualTo(20);
        assertThat(session.get("newLaterCount").asInt()).isEqualTo(all - 20);
        assertThat(dashboardCount()).isEqualTo(20);

        // Chaque nouvelle carte révisée consomme le plafond du jour ; au-delà, une nouvelle carte est refusée.
        for (JsonNode card : session.get("cards")) {
            rate(card.get("id").asText(), "GOOD").andExpect(status().isOk());
        }
        assertThat(states.findAll()).allSatisfy(s -> assertThat(s.introducedAt()).isNotNull());
        JsonNode after = due();
        assertThat(after.get("dueCount").asInt()).isZero();
        assertThat(after.get("newLaterCount").asInt()).isEqualTo(all - 20);
        assertThat(dashboardCount()).isZero();
        String waiting = cards.findByCourseIdIn(java.util.List.of("python-oop-and-modules")).get(0).id();
        rate(waiting, "GOOD").andExpect(status().isConflict());

        // Le lendemain (introductions datées de la veille), le plafond est de nouveau disponible.
        Instant yesterday = Instant.now().minus(Duration.ofDays(1));
        mongo.updateMulti(new org.springframework.data.mongodb.core.query.Query(),
                new org.springframework.data.mongodb.core.query.Update().set("introducedAt", yesterday),
                ReviewState.class);
        JsonNode nextDay = due();
        assertThat(nextDay.get("newCount").asInt()).isEqualTo(Math.min(20, all - 20));
        rate(waiting, "GOOD").andExpect(status().isOk());
    }

    // --- Cartes rédigées et états orphelins (dette « contenu dérivé des examens ») ---

    @Test
    void authoredCardsAreSeededAfterTheExamCardsAndRemovedCardsTakeTheirReviewStatesAlong() throws Exception {
        AuthoredFlashcards authored = new AuthoredFlashcards(objectMapper, resolver, exams,
                "classpath*:flashcards-it/*.json");
        FlashcardSeeder withAuthored = new FlashcardSeeder(exams, authored, cards, mongo);
        try {
            int bank = exams.find(COURSE).orElseThrow().questions().size();
            assertThat(withAuthored.load()).isEqualTo(2);
            Flashcard slicing = cards.findById(Flashcard.authoredIdOf(COURSE, "slicing")).orElseThrow();
            assertThat(slicing.authored()).isTrue();
            assertThat(slicing.position()).isEqualTo(bank);
            assertThat(slicing.back()).isEqualTo("A new list with the items at index 1 and 2");

            validate(COURSE);
            JsonNode session = due();
            assertThat(session.get("dueCount").asInt()).isEqualTo(bank + 2);
            assertThat(session.get("cards").get(bank).get("id").asText()).isEqualTo(slicing.id());
            rate(slicing.id(), "GOOD").andExpect(status().isOk());
            rate(Flashcard.idOf(COURSE, "types"), "GOOD").andExpect(status().isOk());
            // État laissé par une version antérieure (carte disparue avant cette correction).
            states.save(new ReviewState(ReviewState.key(userId, "python-basics:gone"), userId, "python-basics:gone",
                    COURSE, 1, 1, 2.5, Instant.now(), Instant.now(), Rating.GOOD, 1));
        } finally {
            seeder.load(); // fichiers livrés : la carte rédigée disparaît
        }
        assertThat(cards.findById(Flashcard.authoredIdOf(COURSE, "slicing"))).isEmpty();
        assertThat(states.findById(ReviewState.key(userId, Flashcard.authoredIdOf(COURSE, "slicing")))).isEmpty();
        assertThat(states.findById(ReviewState.key(userId, "python-basics:gone"))).isEmpty();
        assertThat(states.findById(ReviewState.key(userId, Flashcard.idOf(COURSE, "types")))).isPresent();
    }

    @Test
    void shippedAuthoredCardsAreInEnglish() throws Exception {
        AuthoredFlashcards shipped = new AuthoredFlashcards(objectMapper, resolver, exams,
                "classpath*:flashcards/*.json");
        shipped.decks().forEach((courseId, deck) -> deck.cards().forEach(card -> {
            String text = card.front() + "\n" + card.back() + "\n" + (card.explanation() == null ? "" : card.explanation());
            assertThat(com.learnai.course.EnglishText.problems(text, com.learnai.course.EnglishText.exceptionsFor(courseId)))
                    .as("%s/%s", courseId, card.id()).filteredOn(p -> !p.startsWith("too few English")).isEmpty();
        }));
    }
}
