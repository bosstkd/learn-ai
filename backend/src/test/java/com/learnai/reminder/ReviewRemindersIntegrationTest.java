package com.learnai.reminder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.activity.ActivityKind;
import com.learnai.activity.LearningActivity;
import com.learnai.activity.LearningDay;
import com.learnai.auth.PublicAddress;
import com.learnai.flashcard.FlashcardRoadmapState;
import com.learnai.flashcard.FlashcardStateBackups;
import com.learnai.flashcard.NewCardQuota;
import com.learnai.flashcard.ReviewStateRepository;
import com.learnai.mail.EmailTemplates;
import com.learnai.mail.MailQueue;
import com.learnai.mail.OutboxEmail;
import com.learnai.mail.OutgoingEmail;
import com.learnai.progress.CourseProgress;
import com.learnai.progress.CourseProgressRepository;
import com.learnai.reminder.ReviewReminderPlan.Outcome;
import com.learnai.roadmap.ProgressStatus;
import com.learnai.roadmap.RoadmapService;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.MutableClock;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.LearnerTimeZones;
import com.learnai.user.User;
import com.learnai.user.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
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

/**
 * Story #32 : préférences de rappel dans le profil, tâche planifiée de détection des cartes dues, email au plus une
 * fois par jour, aucun envoi un jour déjà révisé. Horloge de la tâche maîtrisée ({@link MutableClock}) : jour réel
 * (fuseau UTC par défaut), heure choisie.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ReviewRemindersIntegrationTest {

    private static final String EMAIL = "reminded@example.com";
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
    private MongoTemplate mongo;
    @Autowired
    private ReviewReminderPreferences preferences;
    @Autowired
    private LearnerTimeZones zones;
    @Autowired
    private LearningActivity activity;
    @Autowired
    private RoadmapService roadmaps;
    @Autowired
    private FlashcardRoadmapState flashcards;
    @Autowired
    private MailQueue mail;
    @Autowired
    private PublicAddress address;
    @Autowired
    private UnsubscribeTokens unsubscribeTokens;

    private MutableClock clock;
    private String userId;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        progress.deleteAll();
        states.deleteAll();
        mongo.remove(new Query(), FlashcardStateBackups.COLLECTION);
        mongo.remove(new Query(), NewCardQuota.Counter.class);
        mongo.remove(new Query(), LearningDay.class);
        mongo.remove(new Query(), OutboxEmail.class);
        mailer.clear();
        MvcResult registered = Accounts.register(mvc, mailer, EMAIL, "secret123456");
        userId = json.readTree(registered.getResponse().getContentAsString()).at("/user/id").asText();
        token = Sessions.token(registered);
        mailer.clear();
        clock = new MutableClock(today().atTime(19, 0).toInstant(ZoneOffset.UTC));
    }

    private static LocalDate today() {
        return LocalDate.now(ZoneOffset.UTC);
    }

    private ReviewReminders job(MailQueue queue) {
        return new ReviewReminders(mongo, preferences, zones, activity, roadmaps, flashcards, queue, address, clock,
                true, unsubscribeTokens, ReviewReminders.DEFAULT_NOTHING_DUE_RECHECK);
    }

    private ReviewReminders job() {
        return job(mail);
    }

    /**
     * Story #62 : tâche dont la liste des roadmaps est vide (espion) : ni carte due ni leçon à suivre => le seul
     * moyen d'obtenir NOTHING_DUE (un apprenant a presque toujours une leçon à suivre).
     */
    private RoadmapService nothingToFollow() {
        RoadmapService spy = org.mockito.Mockito.spy(roadmaps);
        org.mockito.Mockito.doReturn(List.of()).when(spy).roadmaps();
        return spy;
    }

    private ReviewReminders job(RoadmapService roadmapService) {
        return new ReviewReminders(mongo, preferences, zones, activity, roadmapService, flashcards, mail, address,
                clock, true, unsubscribeTokens, ReviewReminders.DEFAULT_NOTHING_DUE_RECHECK);
    }

    /** Jour d'activité écrit directement (jour civil {@code day}, actions {@code kinds}). */
    private void activeDay(LocalDate day, ActivityKind... kinds) {
        mongo.save(new LearningDay(LearningDay.key(userId, day.toString()), userId, day.toString(), 1,
                java.util.EnumSet.copyOf(List.of(kinds)), day.atTime(12, 0).toInstant(ZoneOffset.UTC),
                day.atTime(12, 0).toInstant(ZoneOffset.UTC)));
    }

    private JsonNode saveSettings(boolean enabled, int hour) throws Exception {
        MvcResult r = mvc.perform(put("/api/me/review-reminders").cookie(Sessions.cookie(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":" + enabled + ",\"hour\":" + hour + "}"))
                .andExpect(status().isOk()).andReturn();
        return json.readTree(r.getResponse().getContentAsString());
    }

    private void validateCourse() {
        progress.save(new CourseProgress(userId, COURSE, ProgressStatus.VALIDATED, Instant.now()));
    }

    @Test
    void theLearnerReadsAndChangesTheReminderPreferencesOfTheProfile() throws Exception {
        mvc.perform(get("/api/me/review-reminders").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.hour").value(ReviewReminderPlan.DEFAULT_HOUR))
                .andExpect(jsonPath("$.timeZone").value("UTC"))
                .andExpect(jsonPath("$.lastSentDay").isEmpty());

        JsonNode saved = saveSettings(true, 7);
        assertThat(saved.get("enabled").asBoolean()).isTrue();
        assertThat(saved.get("hour").asInt()).isEqualTo(7);
        User stored = users.findById(userId).orElseThrow();
        assertThat(stored.getReviewReminders()).isTrue();
        assertThat(stored.getReviewReminderHour()).isEqualTo(7);

        mvc.perform(put("/api/me/review-reminders").cookie(Sessions.cookie(token))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":true,\"hour\":24}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.hour").exists());
        mvc.perform(put("/api/me/review-reminders").cookie(Sessions.cookie(token))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"hour\":8}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.enabled").exists());
        mvc.perform(get("/api/me/review-reminders")).andExpect(status().isUnauthorized());
        assertThat(users.findById(userId).orElseThrow().getReviewReminderHour()).isEqualTo(7);
    }

    @Test
    void aSummaryEmailIsSentAtMostOnceADayWhenCardsAreDue() throws Exception {
        validateCourse();
        saveSettings(true, 18);

        ReviewReminders.Report first = job().run();
        assertThat(first.sent()).isEqualTo(1);
        List<RecordingMailer.Reminder> sent = mailer.reminders(EMAIL);
        assertThat(sent).hasSize(1);
        assertThat(sent.get(0).dueCount()).isPositive();
        assertThat(sent.get(0).link()).isEqualTo("http://localhost/reviews"); // compte sans langue : pas de ?lang=
        assertThat(sent.get(0).context().zone().getId()).isEqualTo("UTC");
        assertThat(users.findById(userId).orElseThrow().getReviewReminderSentDay()).isEqualTo(today().toString());
        mvc.perform(get("/api/me/review-reminders").cookie(Sessions.cookie(token)))
                .andExpect(jsonPath("$.lastSentDay").value(today().toString()));

        // Plus tard le même jour : rien de plus (story #146 : compte même pas relu avant son échéance).
        clock.advance(Duration.ofHours(2));
        ReviewReminders.Report again = job().run();
        assertThat(again.sent()).isZero();
        assertThat(again.outcomes()).isEmpty();
        assertThat(mailer.reminders(EMAIL)).hasSize(1);

        // Changer l'heure après l'envoi ne déclenche pas un second rappel le même jour.
        saveSettings(true, 20);
        ReviewReminders.Report afterChange = job().run();
        assertThat(afterChange.sent()).isZero();
        assertThat(afterChange.count(Outcome.ALREADY_SENT)).isEqualTo(1);

        // Le lendemain, à l'heure choisie : un nouveau rappel.
        clock.set(today().plusDays(1).atTime(20, 5).toInstant(ZoneOffset.UTC));
        assertThat(job().run().sent()).isEqualTo(1);
        assertThat(mailer.reminders(EMAIL)).hasSize(2);
    }

    @Test
    void storyOneFortySevenTheReminderOffersToResumeTheLessonInProgressInTheAccountLanguage() throws Exception {
        validateCourse();
        saveSettings(true, 18);
        // Sans leçon en cours : story #62, le cours suivant à commencer est proposé (sans section).
        assertThat(job().run().sent()).isEqualTo(1);
        assertThat(mailer.reminders(EMAIL).get(0).courseLink()).startsWith("http://localhost/courses/")
                .doesNotContain("section=");

        // Une section d'un autre cours ouverte : le rappel du lendemain propose de la reprendre (langue du compte).
        mvc.perform(patch("/api/me/locale").cookie(Sessions.cookie(token))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"locale\":\"fr\"}"))
                .andExpect(status().isOk());
        mvc.perform(put("/api/progress/python-data-structures").cookie(Sessions.cookie(token))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"section\":2}"))
                .andExpect(status().isOk());
        clock.set(today().plusDays(1).atTime(18, 30).toInstant(ZoneOffset.UTC));
        assertThat(job().run().sent()).isEqualTo(1);
        RecordingMailer.Reminder second = mailer.reminders(EMAIL).get(1);
        assertThat(second.courseLink())
                .isEqualTo("http://localhost/courses/python-data-structures?section=2&lang=fr");
        assertThat(second.link()).isEqualTo("http://localhost/reviews?lang=fr");
    }

    @Test
    void storyOneFortySevenTheLessonLinkIsBuiltFromTheResumePoint() {
        assertThat(ReviewReminders.courseLink("https://x.org/app/", null, "fr")).isNull();
        assertThat(ReviewReminders.courseLink("https://x.org/app/",
                new com.learnai.roadmap.RoadmapResponse.Resume("ml-basics", "ML", "ml", 3, 2, 5), "en"))
                .isEqualTo("https://x.org/app/courses/ml-basics?section=3&lang=en");
        assertThat(ReviewReminders.courseLink("https://x.org/",
                new com.learnai.roadmap.RoadmapResponse.Resume("ml-basics", "ML", "ml", 0, 0, 5), null))
                .isEqualTo("https://x.org/courses/ml-basics");
    }

    @Test
    void noReminderBeforeTheChosenHourNorWhenDisabledNorWithoutDueCards() throws Exception {
        validateCourse();
        saveSettings(true, 21);
        assertThat(job().run().count(Outcome.TOO_EARLY)).isEqualTo(1);

        saveSettings(false, 18);
        ReviewReminders.Report disabled = job().run();
        assertThat(disabled.outcomes()).isEmpty(); // compte hors de la requête (index sur les rappels activés)

        progress.deleteAll();
        saveSettings(true, 18);
        assertThat(job(nothingToFollow()).run().count(Outcome.NOTHING_DUE)).isEqualTo(1);
        assertThat(mailer.reminders(EMAIL)).isEmpty();
    }

    @Test
    void noReminderOnADayTheLearnerHasAlreadyReviewed() throws Exception {
        validateCourse();
        saveSettings(true, 18);
        MvcResult due = mvc.perform(get("/api/reviews/due").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk()).andReturn();
        String cardId = json.readTree(due.getResponse().getContentAsString()).at("/cards/0/id").asText();
        mvc.perform(post("/api/reviews/" + cardId).cookie(Sessions.cookie(token))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"rating\":\"GOOD\"}"))
                .andExpect(status().isOk());

        // Jour de la révision = jour réel en UTC (fuseau par défaut), comme l'horloge de la tâche.
        ReviewReminders.Report report = job().run();
        assertThat(report.count(Outcome.ALREADY_REVIEWED)).isEqualTo(1);
        assertThat(mailer.reminders(EMAIL)).isEmpty();
    }

    @Test
    void theReminderIsWrittenInTheLanguageOfTheProfile() throws Exception {
        validateCourse();
        saveSettings(true, 18);
        mvc.perform(patch("/api/me/locale").cookie(Sessions.cookie(token))
                .contentType(MediaType.APPLICATION_JSON).content("{\"locale\":\"fr\"}")).andExpect(status().isOk());

        assertThat(job().run().sent()).isEqualTo(1);
        RecordingMailer.Reminder reminder = mailer.reminders(EMAIL).get(0);
        assertThat(reminder.link()).endsWith("reviews?lang=fr");
        assertThat(reminder.context().language()).isEqualTo("fr");
    }

    @Test
    void aReminderThatCouldNotBeQueuedIsRetriedOnTheNextRun() throws Exception {
        validateCourse();
        saveSettings(true, 18);
        MailQueue refusing = new MailQueue() {
            @Override
            public boolean enqueue(OutgoingEmail email) {
                return false;
            }

            @Override
            public void cancel(String to) {
            }
        };
        ReviewReminders.Report failed = job(refusing).run();
        assertThat(failed.failed()).isEqualTo(1);
        assertThat(users.findById(userId).orElseThrow().getReviewReminderSentDay()).isNull();

        assertThat(job().run().sent()).isEqualTo(1);
        assertThat(mailer.reminders(EMAIL)).hasSize(1);
    }

    @Test
    void anUnverifiedAccountIsNeverReminded() throws Exception {
        validateCourse();
        saveSettings(true, 18);
        mongo.updateFirst(Query.query(org.springframework.data.mongodb.core.query.Criteria.where("_id").is(userId)),
                new org.springframework.data.mongodb.core.query.Update().set("emailVerified", false), User.class);
        assertThat(job().run().outcomes()).isEmpty();
    }

    // ----- Story #146

    private Instant nextAt() {
        return users.findById(userId).orElseThrow().getReviewReminderNextAt();
    }

    @Test
    void storyOneFortySixAnAccountIsOnlyReadAgainAtItsStoredNextCheck() throws Exception {
        validateCourse();
        saveSettings(true, 21);
        assertThat(nextAt()).isNull();
        assertThat(job().run().count(Outcome.TOO_EARLY)).isEqualTo(1);
        Instant at21 = today().atTime(21, 0).toInstant(ZoneOffset.UTC);
        assertThat(nextAt()).isEqualTo(at21);

        // Avant l'échéance : compte ignoré par la requête (aucune décision, aucune lecture de cartes).
        clock.set(today().atTime(20, 59).toInstant(ZoneOffset.UTC));
        assertThat(job().run().outcomes()).isEmpty();

        clock.set(at21);
        assertThat(job().run().sent()).isEqualTo(1);
        assertThat(nextAt()).isEqualTo(today().plusDays(1).atTime(21, 0).toInstant(ZoneOffset.UTC));
        clock.set(today().atTime(23, 50).toInstant(ZoneOffset.UTC));
        assertThat(job().run().outcomes()).isEmpty();

        // Le lendemain à l'heure : relu et rappelé.
        clock.set(today().plusDays(1).atTime(21, 0).toInstant(ZoneOffset.UTC));
        assertThat(job().run().sent()).isEqualTo(1);
    }

    @Test
    void storyOneFortySixChangingThePreferencesOrTheTimeZoneClearsTheNextCheck() throws Exception {
        validateCourse();
        saveSettings(true, 21);
        job().run();
        assertThat(nextAt()).isNotNull();
        saveSettings(true, 19);
        assertThat(nextAt()).isNull();
        assertThat(job().run().sent()).isEqualTo(1); // nouvelle heure prise en compte tout de suite

        mongo.updateFirst(Query.query(org.springframework.data.mongodb.core.query.Criteria.where("_id").is(userId)),
                new org.springframework.data.mongodb.core.query.Update().set(User.REVIEW_REMINDER_NEXT_AT,
                        Instant.now().plus(Duration.ofDays(1))), User.class);
        zones.remember(userId, "Europe/Paris");
        assertThat(nextAt()).isNull();
    }

    @Test
    void storyOneFortySixWithoutDueCardsTheAccountIsCheckedAgainWithinTheRecheckDelay() throws Exception {
        saveSettings(true, 18);
        RoadmapService empty = nothingToFollow();
        assertThat(job(empty).run().count(Outcome.NOTHING_DUE)).isEqualTo(1);
        assertThat(nextAt()).isEqualTo(clock.instant().plus(ReviewReminders.DEFAULT_NOTHING_DUE_RECHECK));
        org.mockito.Mockito.reset(empty); // une roadmap (cours à suivre) apparaît dans la soirée
        clock.advance(Duration.ofMinutes(30));
        assertThat(job(empty).run().outcomes()).isEmpty();
        clock.advance(Duration.ofMinutes(30));
        assertThat(job(empty).run().sent()).isEqualTo(1);
    }

    @Test
    void storyOneFortySixAnEndOfSectionQuizAnswerOrAnExamAlsoCountAsReviewedToday() {
        validateCourse();
        for (ActivityKind kind : List.of(ActivityKind.RECALL_ANSWER, ActivityKind.EXAM_ATTEMPT)) {
            mongo.remove(new Query(), LearningDay.class);
            mongo.updateFirst(Query.query(org.springframework.data.mongodb.core.query.Criteria.where("_id")
                            .is(userId)), new org.springframework.data.mongodb.core.query.Update()
                            .set(ReviewReminderPreferences.ENABLED, true).unset(User.REVIEW_REMINDER_NEXT_AT),
                    User.class);
            activity.record(userId, kind);
            assertThat(job().run().count(Outcome.ALREADY_REVIEWED)).as(kind.name()).isEqualTo(1);
        }
        // Passer un quiz de fin de section (ou ouvrir une section) ne compte pas.
        assertThat(ReviewReminders.REVIEW_KINDS).doesNotContain(ActivityKind.RECALL_SKIP,
                ActivityKind.SECTION_READ);
        assertThat(mailer.reminders(EMAIL)).isEmpty();
    }

    @Test
    void storyOneFortySixEveryReminderCarriesAOneClickUnsubscribeLinkThatWorksWithoutSigningIn()
            throws Exception {
        validateCourse();
        saveSettings(true, 18);
        mvc.perform(patch("/api/me/locale").cookie(Sessions.cookie(token))
                .contentType(MediaType.APPLICATION_JSON).content("{\"locale\":\"fr\"}")).andExpect(status().isOk());
        assertThat(job().run().sent()).isEqualTo(1);
        RecordingMailer.Reminder reminder = mailer.reminders(EMAIL).get(0);
        assertThat(reminder.unsubscribeLink()).startsWith("http://localhost/unsubscribe?token=" + userId + ".")
                .endsWith("&lang=fr");
        String unsubscribe = reminder.unsubscribeToken();

        // GET (lien ouvert par la messagerie ou un analyseur) : redirection vers la page, JAMAIS de désinscription.
        mvc.perform(get("/api/reminders/unsubscribe").param("token", unsubscribe).param("lang", "fr"))
                .andExpect(status().isFound())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("Location", "http://localhost/unsubscribe?token=" + unsubscribe + "&lang=fr"));
        assertThat(users.findById(userId).orElseThrow().getReviewReminders()).isTrue();

        // POST sans session : désinscrit (idempotent), heure gardée, plus aucun rappel.
        for (int i = 0; i < 2; i++) {
            mvc.perform(post("/api/reminders/unsubscribe").param("token", unsubscribe))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value("REVIEW_REMINDERS_UNSUBSCRIBED"));
        }
        User stored = users.findById(userId).orElseThrow();
        assertThat(stored.getReviewReminders()).isFalse();
        assertThat(stored.getReviewReminderHour()).isEqualTo(18);
        clock.set(today().plusDays(1).atTime(19, 0).toInstant(ZoneOffset.UTC));
        assertThat(job().run().outcomes()).isEmpty();

        mvc.perform(post("/api/reminders/unsubscribe").param("token", "x.y"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.token").exists());
        mvc.perform(post("/api/reminders/unsubscribe")).andExpect(status().isBadRequest());
    }

    @Test
    void storySixtyTwoWithoutDueCardsTheDailyReminderOffersTheLessonAndTellsTheStreak() throws Exception {
        saveSettings(true, 18);
        activeDay(today().minusDays(2), ActivityKind.FLASHCARD_REVIEW);
        activeDay(today().minusDays(1), ActivityKind.SECTION_COMPLETED);

        ReviewReminders.Report report = job().run();
        assertThat(report.sent()).isEqualTo(1);
        RecordingMailer.Reminder sent = mailer.reminders(EMAIL).get(0);
        assertThat(sent.dueCount()).isZero();
        assertThat(sent.courseLink()).isEqualTo("http://localhost/courses/" + COURSE); // 1er cours à commencer
        assertThat(sent.streak()).isEqualTo(2); // série d'hier, à prolonger aujourd'hui
    }

    @org.springframework.beans.factory.annotation.Autowired
    EmailTemplates templates;

    /**
     * Story #154 (dette « email de rappel #62 ») : l'email quotidien EFFECTIVEMENT produit par la tâche (sans carte
     * due) est le rappel de cours : objet de série, lien de la leçon construit par {@code EmailLinks.course}, lien de
     * désinscription en un clic, dans la langue du compte.
     */
    @Test
    void storyOneFiftyFourTheDailyCourseReminderEmailIsBuiltFromTheJobAndCarriesTheLessonLink() throws Exception {
        saveSettings(true, 18);
        activeDay(today().minusDays(1), ActivityKind.SECTION_COMPLETED);

        assertThat(job().run().sent()).isEqualTo(1);
        RecordingMailer.Reminder sent = mailer.reminders(EMAIL).get(0);
        assertThat(sent.dueCount()).isZero();
        assertThat(sent.courseLink()).isEqualTo("http://localhost/courses/" + COURSE);
        EmailTemplates.RenderedEmail email = templates.reviewReminder(sent.link(), sent.unsubscribeLink(),
                sent.courseLink(), sent.dueCount(), sent.streak(), sent.context());
        assertThat(email.subject()).contains("1-day streak");
        assertThat(email.body()).contains("Pick up your lesson here:\n\n" + sent.courseLink() + "\n")
                .contains(sent.unsubscribeLink()).doesNotContain("{");
    }

    @Test
    void storySixtyTwoAShownSectionDoesNotCountButAFinishedSectionDoesAsTheActivityOfTheDay() throws Exception {
        saveSettings(true, 18);
        activeDay(today(), ActivityKind.SECTION_READ, ActivityKind.RECALL_SKIP);
        assertThat(job().run().sent()).isEqualTo(1);
        assertThat(mailer.reminders(EMAIL).get(0).streak()).isZero();

        mongo.remove(new Query(), OutboxEmail.class);
        mongo.updateFirst(Query.query(org.springframework.data.mongodb.core.query.Criteria.where("_id").is(userId)),
                new org.springframework.data.mongodb.core.query.Update()
                        .unset(ReviewReminderPreferences.SENT_DAY).unset(ReviewReminderPreferences.SENT_AT)
                        .unset(User.REVIEW_REMINDER_NEXT_AT), User.class);
        // Story #156 : section seulement affichée (fin pas vue) => toujours pas d'activité du jour.
        mvc.perform(put("/api/progress/" + COURSE).cookie(Sessions.cookie(token))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"section\":1}"))
                .andExpect(status().isOk());
        assertThat(job().run().count(Outcome.ALREADY_REVIEWED)).isZero();
        mongo.remove(new Query(), OutboxEmail.class);
        mongo.updateFirst(Query.query(org.springframework.data.mongodb.core.query.Criteria.where("_id").is(userId)),
                new org.springframework.data.mongodb.core.query.Update()
                        .unset(ReviewReminderPreferences.SENT_DAY).unset(ReviewReminderPreferences.SENT_AT)
                        .unset(User.REVIEW_REMINDER_NEXT_AT), User.class);
        mailer.clear();
        // Fin de la section vue pour la première fois = section terminée : pas de rappel ce jour-là.
        mvc.perform(put("/api/progress/" + COURSE).cookie(Sessions.cookie(token))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"section\":1,\"reachedEnd\":true}"))
                .andExpect(status().isOk());
        assertThat(job().run().count(Outcome.ALREADY_REVIEWED)).isEqualTo(1);
        assertThat(mailer.reminders(EMAIL)).isEmpty();
    }
}
