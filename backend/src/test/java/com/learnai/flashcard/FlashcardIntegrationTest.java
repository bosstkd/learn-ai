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
    private com.learnai.exam.ExamBank examBank;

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
        mongo.remove(new org.springframework.data.mongodb.core.query.Query(), FlashcardStateBackups.COLLECTION);
        mongo.remove(new org.springframework.data.mongodb.core.query.Query(), NewCardQuota.Counter.class);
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
        int authoredCards = shippedAuthored().decks().values().stream().mapToInt(d -> d.cards().size()).sum();
        int recallCards = recallBank.all().values().stream().mapToInt(java.util.List::size).sum();
        assertThat(recallCards).as("story #110: every recall question is a flashcard").isGreaterThanOrEqualTo(192);
        // Story #59 : + une carte par point clé de chaque cours qui a un examen.
        int takeawayCards = exams.all().keySet().stream().mapToInt(this::takeawayCount).sum();
        assertThat(takeawayCards).as("story #59: every key takeaway is a flashcard").isGreaterThanOrEqualTo(400);
        assertThat(cards.findAll()).filteredOn(Flashcard::active)
                .hasSize(questions + authoredCards + recallCards + takeawayCards);
        assertThat(seeder.load()).isZero();
        Flashcard card = cards.findById(Flashcard.idOf(COURSE, "types")).orElseThrow();
        assertThat(card.back()).isEqualTo("float");
        // Story #110 : carte d'une question de rappel = énoncé / bonne réponse, après les cartes de l'examen.
        com.learnai.exam.ExamDefinition.Question q = recallBank.find(COURSE).get(0);
        Flashcard recall = cards.findById(Flashcard.recallIdOf(COURSE, q.id())).orElseThrow();
        assertThat(recall.front()).isEqualTo(q.prompt());
        assertThat(recall.questionId()).isNull();
        assertThat(recall.position()).isGreaterThanOrEqualTo(exams.find(COURSE).orElseThrow().questions().size());
    }

    @Test
    void storyFiftyNineKeyTakeawaysOfAValidatedCourseBecomeFlashcardsRatedWithSm2() throws Exception {
        java.util.List<com.learnai.course.CourseSection> sections = keyTakeaways.sectionsByCourse().get(COURSE);
        com.learnai.course.CourseSection section = sections.get(0);
        String firstId = Flashcard.takeawayIdOf(COURSE, section.order(), 1);
        Flashcard card = cards.findById(firstId).orElseThrow();
        assertThat(card.back()).isEqualTo(section.keyTakeaways().get(0));
        assertThat(card.front()).startsWith(section.title() + " — ").isNotEqualTo(card.back());
        assertThat(cards.findAll()).filteredOn(c -> c.courseId().equals(COURSE) && c.takeaway() && c.active())
                .hasSize(takeawayCount(COURSE));

        // Pas de carte tant que le cours n'est pas validé.
        rate(firstId, "GOOD").andExpect(status().isForbidden());
        validate(COURSE);

        // « Facile » / « difficile » / « à revoir » : intervalles SM-2.
        rate(firstId, "EASY").andExpect(status().isOk())
                .andExpect(jsonPath("$.repetitions").value(1)).andExpect(jsonPath("$.intervalDays").value(1))
                .andExpect(jsonPath("$.easeFactor").value(2.6));
        String second = Flashcard.takeawayIdOf(COURSE, section.order(), 2);
        rate(second, "AGAIN").andExpect(status().isOk())
                .andExpect(jsonPath("$.repetitions").value(0)).andExpect(jsonPath("$.repeatToday").value(true));

        // Échéance atteinte : la carte revient en tête de séance, marquée « point clé », et compte au tableau de bord.
        ReviewState stored = states.findById(ReviewState.key(userId, firstId)).orElseThrow();
        states.save(new ReviewState(stored.id(), userId, firstId, COURSE, stored.repetitions(), stored.intervalDays(),
                stored.easeFactor(), Instant.now().minus(Duration.ofMinutes(1)), stored.lastReviewedAt(),
                stored.lastRating(), stored.reviews(), stored.introducedAt(), null));
        JsonNode session = due();
        JsonNode head = session.get("cards").get(0);
        assertThat(head.get("id").asText()).isEqualTo(firstId);
        assertThat(head.get("keyTakeaway").asBoolean()).isTrue();
        assertThat(head.get("back").asText()).isEqualTo(section.keyTakeaways().get(0));
        assertThat(head.get("nextIntervals").get("GOOD").asInt()).isEqualTo(6);
        assertThat(session.get("cards").get(session.get("cards").size() - 1).get("keyTakeaway").asBoolean())
                .as("the AGAIN card is repeated at the end of the session").isTrue();
        assertThat(dashboardCount()).isEqualTo(session.get("dueCount").asInt());
        MvcResult dashboard = mvc.perform(get("/api/dashboard").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk()).andReturn();
        assertThat(json.readTree(dashboard.getResponse().getContentAsString()).get("flashcardsDue").asInt())
                .isEqualTo(session.get("dueCount").asInt());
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
        int bank = todaysDeck(deckSize(COURSE)); // examen + rappel (story #110), plafonné (story #57)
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
        // L'état réécrit ci-dessus n'a plus d'introducedAt : la carte due + le plafond entier de nouvelles cartes.
        assertThat(again.get("dueCount").asInt()).isEqualTo(1 + todaysDeck(deckSize(COURSE) - 1));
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
        int bank = todaysDeck(deckSize(COURSE)); // examen + rappel (story #110), plafonné (story #57)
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
                    .isEqualTo(todaysDeck(deckSize(COURSE) - 1));
        }
        // Le GET ne retient pas le fuseau (aucune écriture) : seule une révision le fait.
        assertThat(users.findById(userId).orElseThrow().getTimeZone()).isNull();
    }

    // --- Story #99 : un fuseau déclaré par le navigateur ne peut pas avancer le jour ---

    @Test
    void changingTheTimeZoneDoesNotReopenTheDailyLimitOfNewCards() throws Exception {
        for (String course : java.util.List.of("python-basics", "python-data-structures", "python-oop-and-modules")) {
            validate(course);
        }
        String home = "Pacific/Pago_Pago"; // UTC-11
        String far = "Pacific/Kiritimati"; // UTC+14 : toujours un autre jour calendaire que Pago Pago
        JsonNode session = mvcDue(home);
        for (JsonNode card : session.get("cards")) {
            rateIn(home, card.get("id").asText(), "GOOD").andExpect(status().isOk());
        }
        assertThat(mvcDue(home).get("dueCount").asInt()).isZero();
        assertThat(mvcDue(home).get("timeZone").get("zone").asText()).isEqualTo(home);
        assertThat(mvcDue(home).get("timeZone").get("pendingZone").isNull()).isTrue();

        // Story #101 : l'apprenant est prévenu dès le chargement (GET, rien d'écrit) que le nouveau fuseau attendra.
        JsonNode announced = mvcDue(far).get("timeZone");
        assertThat(announced.get("zone").asText()).isEqualTo(home);
        assertThat(announced.get("pendingZone").asText()).isEqualTo(far);
        java.time.ZoneId pagoZone = java.time.ZoneId.of(home);
        assertThat(Instant.parse(announced.get("pendingFrom").asText()))
                .isEqualTo(LocalDate.now(pagoZone).plusDays(1).atStartOfDay(pagoZone).toInstant());
        assertThat(users.findById(userId).orElseThrow().getPendingTimeZone()).isNull();

        // Le navigateur déclare soudain un fuseau où il est déjà « demain » : le jour en cours reste celui de
        // Pago Pago, aucune nouvelle carte n'est proposée ni acceptée.
        assertThat(mvcDue(far).get("dueCount").asInt()).isZero();
        String waiting = cards.findByCourseIdIn(java.util.List.of("python-oop-and-modules")).get(0).id();
        rateIn(far, waiting, "GOOD").andExpect(status().isConflict());
        com.learnai.user.User user = users.findById(userId).orElseThrow();
        assertThat(user.getTimeZone()).isEqualTo(home);
        assertThat(user.getPendingTimeZone()).isEqualTo(far);
        java.time.ZoneId pago = java.time.ZoneId.of(home);
        Instant pagoMidnight = LocalDate.now(pago).plusDays(1).atStartOfDay(pago).toInstant();
        assertThat(user.getPendingTimeZoneAt()).isEqualTo(pagoMidnight);
        assertThat(timeZones.zoneOf(userId)).isEqualTo(pago);
        // enregistré : toujours annoncé, même sans en-tête
        MvcResult noHeader = mvc.perform(get("/api/reviews/due").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk()).andReturn();
        assertThat(json.readTree(noHeader.getResponse().getContentAsString()).at("/timeZone/pendingZone").asText())
                .isEqualTo(far);

        // Le nouveau fuseau s'applique au début du jour suivant de l'ancien (simulé : échéance passée).
        mongo.updateFirst(org.springframework.data.mongodb.core.query.Query.query(
                        org.springframework.data.mongodb.core.query.Criteria.where("_id").is(userId)),
                new org.springframework.data.mongodb.core.query.Update().set("pendingTimeZoneAt",
                        Instant.now().minusSeconds(60)), com.learnai.user.User.class);
        assertThat(timeZones.zoneOf(userId)).isEqualTo(java.time.ZoneId.of(far));
        // Ce nouveau jour commence à l'entrée en vigueur : les cartes introduites juste avant ne comptent plus.
        mongo.updateMulti(new org.springframework.data.mongodb.core.query.Query(),
                new org.springframework.data.mongodb.core.query.Update().set("introducedAt",
                        Instant.now().minusSeconds(120)), ReviewState.class);
        assertThat(mvcDue(far).get("newCount").asInt()).isPositive();
        rateIn(far, waiting, "GOOD").andExpect(status().isOk());
        user = users.findById(userId).orElseThrow();
        assertThat(user.getTimeZone()).isEqualTo(far);
        assertThat(user.getPendingTimeZone()).isNull();
        assertThat(user.getTimeZoneSince()).isNotNull();
    }

    private JsonNode mvcDue(String zone) throws Exception {
        MvcResult r = mvc.perform(get("/api/reviews/due").header("X-Time-Zone", zone).cookie(Sessions.cookie(token)))
                .andExpect(status().isOk()).andReturn();
        return json.readTree(r.getResponse().getContentAsString());
    }

    // --- Plafond de nouvelles cartes par jour (dette « pas de plafond ») ---

    @Test
    void aPlacementThatValidatesManyCoursesOnlyAddsTheDailyNumberOfNewCards() throws Exception {
        for (String course : java.util.List.of("python-basics", "python-data-structures", "python-oop-and-modules")) {
            validate(course);
        }
        int all = cards.findByCourseIdInAndRetiredAtIsNull(
                java.util.List.of("python-basics", "python-data-structures", "python-oop-and-modules")).size();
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
        // ... et le compteur atomique du jour est celui d'hier (story #98).
        mongo.remove(new org.springframework.data.mongodb.core.query.Query(), NewCardQuota.Counter.class);
        JsonNode nextDay = due();
        assertThat(nextDay.get("newCount").asInt()).isEqualTo(Math.min(20, all - 20));
        rate(waiting, "GOOD").andExpect(status().isOk());
    }

    // --- Cartes rédigées, cartes retirées puis purgées (story #98 : plus de purge « $nin » au démarrage) ---

    private AuthoredFlashcards fixtureAuthored() throws Exception {
        return new AuthoredFlashcards(objectMapper, resolver, exams, "classpath*:flashcards-it/*.json");
    }

    private AuthoredFlashcards shippedAuthored() {
        try {
            // story #131 : avec leurs traductions livrées, comme le seeder de l'application
            return new AuthoredFlashcards(objectMapper, resolver, exams, "classpath*:flashcards/*.json",
                    new com.learnai.i18n.ContentTranslations(resolver, "classpath*:i18n/fr"));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private FlashcardSeeder seeder(AuthoredFlashcards authored, Duration retention) {
        return new FlashcardSeeder(examBank, authored, recallBank, cards, mongo, java.time.Clock.systemUTC(), retention,
                new FlashcardStateBackups(mongo), OnlineFlashcards.none(), keyTakeaways);
    }

    /** Plafond par défaut de nouvelles cartes par jour ({@code FLASHCARDS_NEW_PER_DAY}). */
    private static final int NEW_PER_DAY = 20;

    /**
     * Nouvelles cartes servies aujourd'hui : story #57, un seul cours (banque de 15 questions + rappel) dépasse le
     * plafond quotidien.
     */
    private static int todaysDeck(int newCards) {
        return Math.min(newCards, NEW_PER_DAY);
    }

    /**
     * Cartes d'un cours validé : questions de l'examen + questions de rappel (story #110) + points clés (story #59),
     * sans carte rédigée.
     */
    private int deckSize(String courseId) {
        return exams.find(courseId).orElseThrow().questions().size() + recallBank.find(courseId).size()
                + takeawayCount(courseId);
    }

    @Autowired
    private com.learnai.exam.RecallBank recallBank;

    @Autowired
    private KeyTakeawayFlashcards keyTakeaways;

    /** Points clés d'un cours (story #59) = ses cartes générées. */
    private int takeawayCount(String courseId) {
        return keyTakeaways.sectionsByCourse().getOrDefault(courseId, java.util.List.of()).stream()
                .mapToInt(s -> s.keyTakeaways().size()).sum();
    }

    @Test
    void authoredCardsAreSeededAfterTheExamCardsAndRetiredCardsKeepTheirReviewStatesUntilPurged() throws Exception {
        FlashcardSeeder withAuthored = seeder(fixtureAuthored(), Duration.ofDays(30));
        String slicingId = Flashcard.authoredIdOf(COURSE, "slicing");
        String slicingState = ReviewState.key(userId, slicingId);
        try {
            assertThat(shippedAuthored().cardsOf(COURSE, 0)).as("fixture course without shipped cards").isEmpty();
            int bank = exams.find(COURSE).orElseThrow().questions().size();
            // + les cartes livrées, inconnues de la fixture, retirées le temps du test
            int shipped = shippedAuthored().decks().values().stream().mapToInt(d -> d.cards().size()).sum();
            // + les cartes de rappel (story #110) des cours dont le nombre de cartes rédigées change : leur position suit
            AuthoredFlashcards fixture = fixtureAuthored();
            AuthoredFlashcards shippedCards = shippedAuthored();
            int moved = recallBank.all().entrySet().stream()
                    .filter(e -> fixture.cardsOf(e.getKey(), 0).size() != shippedCards.cardsOf(e.getKey(), 0).size())
                    .mapToInt(e -> e.getValue().size() + takeawayCount(e.getKey())).sum(); // + points clés (story #59)
            assertThat(withAuthored.load()).isEqualTo(2 + shipped + moved);
            Flashcard slicing = cards.findById(slicingId).orElseThrow();
            assertThat(slicing.authored()).isTrue();
            assertThat(slicing.position()).isEqualTo(bank);
            assertThat(slicing.back()).isEqualTo("A new list with the items at index 1 and 2");

            validate(COURSE);
            JsonNode session = due();
            // Cartes de l'examen, 2 cartes rédigées, cartes de rappel (story #110) ; au-delà du plafond quotidien : plus tard.
            assertThat(session.get("dueCount").asInt() + session.get("newLaterCount").asInt())
                    .isEqualTo(bank + 2 + recallBank.find(COURSE).size() + takeawayCount(COURSE));
            assertThat(session.get("cards").get(bank).get("id").asText()).isEqualTo(slicingId);
            rate(slicingId, "GOOD").andExpect(status().isOk());
            rate(Flashcard.idOf(COURSE, "types"), "GOOD").andExpect(status().isOk());

            // Une instance qui ne connaît pas la carte (version plus ancienne) redémarre : carte RETIRÉE, rien effacé.
            assertThat(seeder.load()).isPositive();
            Flashcard retired = cards.findById(slicingId).orElseThrow();
            assertThat(retired.active()).isFalse();
            assertThat(states.findById(slicingState)).isPresent();
            assertThat(due().findValuesAsText("id")).doesNotContain(slicingId);
            rate(slicingId, "GOOD").andExpect(status().isNotFound());

            // La version qui la connaît redémarre : remise en service avec son historique intact.
            withAuthored.load();
            assertThat(cards.findById(slicingId).orElseThrow().active()).isTrue();
            assertThat(states.findById(slicingState).orElseThrow().reviews()).isEqualTo(1);
        } finally {
            seeder.load(); // fichiers livrés : les cartes de la fixture sont retirées
        }
        // Un état dont la carte est inconnue de cette instance n'est plus effacé au démarrage.
        states.save(new ReviewState(ReviewState.key(userId, "python-basics:from-a-newer-version"), userId,
                "python-basics:from-a-newer-version", COURSE, 1, 1, 2.5, Instant.now(), Instant.now(), Rating.GOOD, 1));
        seeder.load();
        assertThat(states.findById(slicingState)).isPresent();
        assertThat(states.findById(ReviewState.key(userId, "python-basics:from-a-newer-version"))).isPresent();

        // Après le délai de conservation : la carte retirée et SES états sont supprimés, rien d'autre.
        seeder(shippedAuthored(), Duration.ZERO).load();
        assertThat(cards.findById(slicingId)).isEmpty();
        assertThat(states.findById(slicingState)).isEmpty();
        assertThat(states.findById(ReviewState.key(userId, "python-basics:from-a-newer-version"))).isPresent();
        assertThat(states.findById(ReviewState.key(userId, Flashcard.idOf(COURSE, "types")))).isPresent();
    }

    // --- Story #98 : renommer une question garde l'historique de révision de sa carte ---

    @Test
    void renamingAQuestionKeepsTheReviewHistoryOfItsCard() throws Exception {
        validate(COURSE);
        String typesId = Flashcard.idOf(COURSE, "types");
        rate(typesId, "GOOD").andExpect(status().isOk());
        ReviewState before = states.findById(ReviewState.key(userId, typesId)).orElseThrow();
        // Version précédente : la même question s'appelait « number-types » (même recto).
        Flashcard current = cards.findById(typesId).orElseThrow();
        String oldId = Flashcard.idOf(COURSE, "number-types");
        cards.deleteById(typesId);
        cards.save(new Flashcard(oldId, COURSE, "number-types", current.position(), current.front(),
                current.back(), current.explanation()));
        states.deleteById(before.id());
        ReviewState old = new ReviewState(ReviewState.key(userId, oldId), userId, oldId, COURSE,
                before.repetitions(), before.intervalDays(), before.easeFactor(), before.dueAt(),
                before.lastReviewedAt(), before.lastRating(), before.reviews(), before.introducedAt());
        states.save(old);

        seeder.load(); // nouvelle version : question renommée « types »

        ReviewState moved = states.findById(ReviewState.key(userId, typesId)).orElseThrow();
        assertThat(moved.cardId()).isEqualTo(typesId);
        assertThat(moved.reviews()).isEqualTo(before.reviews());
        assertThat(moved.dueAt()).isEqualTo(before.dueAt());
        assertThat(moved.introducedAt()).isEqualTo(before.introducedAt());
        assertThat(states.findById(old.id())).isEmpty();
        assertThat(cards.findById(oldId).orElseThrow().active()).isFalse();
        assertThat(due().findValuesAsText("id")).doesNotContain(typesId); // pas redevenue nouvelle
        assertThat(seeder.load()).isZero();
    }

    // --- Story #100 : renommage sans déclaration signalé ---

    @Test
    void anUndeclaredRenameOfAReviewedCardIsReported() throws Exception {
        validate(COURSE);
        String typesId = Flashcard.idOf(COURSE, "types");
        rate(typesId, "GOOD").andExpect(status().isOk());
        ReviewState before = states.findById(ReviewState.key(userId, typesId)).orElseThrow();
        // Version précédente : « number-types », AUTRE énoncé, et la nouvelle version oublie formerIds.
        Flashcard current = cards.findById(typesId).orElseThrow();
        String oldId = Flashcard.idOf(COURSE, "number-types");
        cards.deleteById(typesId);
        cards.save(new Flashcard(oldId, COURSE, "number-types", current.position(), "Which type has 3.0 in Python?",
                current.back(), current.explanation()));
        states.deleteById(before.id());
        mongo.remove(org.springframework.data.mongodb.core.query.Query.query(
                org.springframework.data.mongodb.core.query.Criteria.where("_id").is(before.id())),
                FlashcardStateBackups.COLLECTION);
        states.save(new ReviewState(ReviewState.key(userId, oldId), userId, oldId, COURSE, before.repetitions(),
                before.intervalDays(), before.easeFactor(), before.dueAt(), before.lastReviewedAt(),
                before.lastRating(), before.reviews(), before.introducedAt()));

        seeder.load();

        assertThat(seeder.lastUndeclaredRenames()).containsExactly(new FlashcardRenames.Undeclared(COURSE,
                java.util.List.of(oldId), java.util.List.of(typesId)));
        assertThat(states.findById(ReviewState.key(userId, oldId))).as("history kept, still recoverable")
                .isPresent();
        assertThat(seeder.load()).isZero();
        assertThat(seeder.lastUndeclaredRenames()).as("reported once, when the card disappears").isEmpty();
    }

    // --- Story #100 : déploiement progressif depuis une version antérieure à la story #98 ---

    /** Ce que fait une instance d'avant la story #98 à son redémarrage : cartes ET états inconnus supprimés. */
    private void restartOfAPre98Instance(java.util.Set<String> knownCardIds) {
        mongo.remove(org.springframework.data.mongodb.core.query.Query.query(
                org.springframework.data.mongodb.core.query.Criteria.where("_id").nin(knownCardIds)), Flashcard.class);
        mongo.remove(org.springframework.data.mongodb.core.query.Query.query(
                org.springframework.data.mongodb.core.query.Criteria.where("cardId").nin(knownCardIds)),
                ReviewState.class);
    }

    @Test
    void reviewStatesDeletedByAnInstanceOfAnOlderVersionAreRestored() throws Exception {
        validate(COURSE);
        String typesId = Flashcard.idOf(COURSE, "types");
        rate(typesId, "GOOD").andExpect(status().isOk());
        ReviewState reviewed = states.findById(ReviewState.key(userId, typesId)).orElseThrow();
        // L'ancienne version ne connaît pas la question « types » (ajoutée depuis).
        java.util.Set<String> oldCatalog = new java.util.HashSet<>();
        cards.findAll().forEach(c -> oldCatalog.add(c.id()));
        oldCatalog.remove(typesId);
        restartOfAPre98Instance(oldCatalog);
        assertThat(cards.findById(typesId)).isEmpty();
        assertThat(states.findById(reviewed.id())).isEmpty();

        // Vérification périodique d'une instance de cette version : cartes manquantes => rechargement.
        assertThat(seeder.repair()).isTrue();
        assertThat(cards.findById(typesId)).isPresent();
        assertThat(states.findById(reviewed.id())).contains(reviewed);
        assertThat(seeder.repair()).as("nothing missing any more").isFalse();
        assertThat(due().findValuesAsText("id")).doesNotContain(typesId); // pas redevenue nouvelle

        // Un état écrit par l'ANCIENNE version (sans copie) est copié au chargement suivant, puis protégé.
        String otherId = cards.findByCourseIdInAndRetiredAtIsNull(java.util.List.of(COURSE)).stream()
                .map(Flashcard::id).filter(id -> !id.equals(typesId)).sorted().findFirst().orElseThrow();
        ReviewState byOldInstance = new ReviewState(ReviewState.key(userId, otherId), userId, otherId, COURSE, 1, 1,
                2.5, Instant.now().plus(Duration.ofDays(1)), Instant.now(), Rating.GOOD, 1, Instant.now());
        states.save(byOldInstance);
        byOldInstance = states.findById(byOldInstance.id()).orElseThrow(); // instants tronqués à la ms
        seeder.load(); // redémarrage d'une instance de cette version
        oldCatalog.remove(otherId);
        restartOfAPre98Instance(oldCatalog);
        assertThat(states.findById(byOldInstance.id())).isEmpty();
        seeder.load();
        assertThat(states.findById(byOldInstance.id())).contains(byOldInstance);
        assertThat(states.findById(reviewed.id())).contains(reviewed);
    }

    @Test
    void aStateLegitimatelyDeletedIsNotRestored() throws Exception {
        validate(COURSE);
        String typesId = Flashcard.idOf(COURSE, "types");
        rate(typesId, "GOOD").andExpect(status().isOk());
        assertThat(mongo.count(new org.springframework.data.mongodb.core.query.Query(),
                FlashcardStateBackups.COLLECTION)).isEqualTo(1);
        // Purge d'une carte retirée depuis longtemps : l'état ET sa copie disparaissent.
        mongo.updateFirst(org.springframework.data.mongodb.core.query.Query.query(
                org.springframework.data.mongodb.core.query.Criteria.where("_id").is(typesId)),
                org.springframework.data.mongodb.core.query.Update.update("retiredAt",
                        Instant.now().minus(Duration.ofDays(60))), Flashcard.class);
        assertThat(seeder.purgeRetired(Instant.now().minus(Duration.ofDays(30)), java.util.Set.of())).isEqualTo(1);
        assertThat(states.findById(ReviewState.key(userId, typesId))).isEmpty();
        assertThat(mongo.count(new org.springframework.data.mongodb.core.query.Query(),
                FlashcardStateBackups.COLLECTION)).isZero();
        seeder.load(); // la carte revient (toujours dans le catalogue), sans état : rien n'est rétabli
        assertThat(cards.findById(typesId)).isPresent();
        assertThat(states.findById(ReviewState.key(userId, typesId))).isEmpty();
    }

    // --- Story #98 : plafond de nouvelles cartes atomique ---

    @Test
    void simultaneousReviewsOfDifferentNewCardsNeverExceedTheDailyLimit() throws Exception {
        java.util.List<String> courses = java.util.List.of("python-basics", "python-data-structures",
                "python-oop-and-modules");
        courses.forEach(this::validate);
        java.util.List<String> fresh = cards.findByCourseIdInAndRetiredAtIsNull(courses).stream()
                .map(Flashcard::id).sorted().toList();
        int limit = 20;
        for (String cardId : fresh.subList(0, limit - 1)) {
            service.review(userId, cardId, "GOOD");
        }
        // Une seule place reste : huit nouvelles cartes différentes révisées au même moment => une seule acceptée.
        assertThat(concurrentFirstReviews(service, userId, fresh.subList(limit - 1, limit + 7))).isEqualTo(1);
        long introduced = states.findAll().stream().filter(s -> s.userId().equals(userId)).count();
        assertThat(introduced).isEqualTo(limit);
        // Deux révisions simultanées de la MÊME nouvelle carte ne consomment qu'une place.
        mongo.remove(new org.springframework.data.mongodb.core.query.Query(), NewCardQuota.Counter.class);
        mongo.updateMulti(new org.springframework.data.mongodb.core.query.Query(),
                new org.springframework.data.mongodb.core.query.Update().set("introducedAt",
                        Instant.now().minus(Duration.ofDays(2))), ReviewState.class);
        String next = fresh.get(limit + 8);
        assertThat(concurrentReviews(service, userId, next)).isEqualTo(1);
        assertThat(mongo.findAll(NewCardQuota.Counter.class)).singleElement()
                .satisfies(c -> assertThat(c.count()).isEqualTo(1));
    }

    @Autowired
    private NewCardQuota quota;

    /** Réservations simultanées de 32 cartes pour 5 places : exactement 5 réussissent, aussi sur plusieurs jours. */
    @Test
    void theDailyQuotaIsReservedAtomically() throws Exception {
        assertThat(concurrentReservations(quota, userId, 32, 5)).isEqualTo(5);
        assertThat(quota.used(userId, ZoneOffset.UTC)).isEqualTo(5);
        String reserved = mongo.findAll(NewCardQuota.Counter.class).get(0).cardIds().get(0);
        assertThat(quota.reserve(userId, reserved, ZoneOffset.UTC, 5)).as("same card, already counted").isTrue();
        assertThat(quota.reserve(userId, "card-other", ZoneOffset.UTC, 5)).as("limit reached").isFalse();
        quota.release(userId, reserved, ZoneOffset.UTC);
        assertThat(quota.used(userId, ZoneOffset.UTC)).isEqualTo(4);
    }

    /** {@code threads} réservations simultanées de cartes différentes ; renvoie le nombre de réservations accordées. */
    static int concurrentReservations(NewCardQuota quota, String userId, int threads, int limit) throws Exception {
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(threads);
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        try {
            java.util.List<java.util.concurrent.Future<Boolean>> results = new java.util.ArrayList<>();
            for (int i = 0; i < threads; i++) {
                String cardId = "card-" + i;
                results.add(pool.submit(() -> {
                    start.await();
                    return quota.reserve(userId, cardId, ZoneOffset.UTC, limit);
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

    /** Premières révisions simultanées de cartes différentes ; renvoie le nombre de révisions acceptées. */
    static int concurrentFirstReviews(FlashcardService service, String userId, java.util.List<String> cardIds)
            throws Exception {
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(cardIds.size());
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        try {
            java.util.List<java.util.concurrent.Future<Boolean>> results = new java.util.ArrayList<>();
            for (String cardId : cardIds) {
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

    @Test
    void shippedAuthoredCardsAreInEnglish() throws Exception {
        AuthoredFlashcards shipped = shippedAuthored();
        assertThat(shipped.decks()).as("authored flashcards are shipped (story #98)").isNotEmpty();
        shipped.decks().forEach((courseId, deck) -> deck.cards().forEach(card -> {
            String text = card.front() + "\n" + card.back() + "\n" + (card.explanation() == null ? "" : card.explanation());
            assertThat(com.learnai.course.EnglishText.problems(text, com.learnai.course.EnglishText.exceptionsFor(courseId)))
                    .as("%s/%s", courseId, card.id()).filteredOn(p -> !p.startsWith("too few English")).isEmpty();
        }));
    }
}
