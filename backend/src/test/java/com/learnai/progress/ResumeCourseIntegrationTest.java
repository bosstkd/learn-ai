package com.learnai.progress;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.course.CourseReading;
import com.learnai.course.CourseReadingRepository;
import com.learnai.course.CourseReadingService;
import com.learnai.roadmap.ProgressStatus;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/** Story #25 : PUT /api/progress/{courseId} enregistre la dernière section ouverte ; la roadmap propose de reprendre. */
@SpringBootTest
@AutoConfigureMockMvc
class ResumeCourseIntegrationTest {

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
    private CourseReadingRepository readings;

    @Autowired
    private CourseReadingService readingService;

    @Autowired
    private ProgressService progressService;

    @Autowired
    private ProgressSectionCopiesMigration migration;

    @Autowired
    private MongoTemplate mongo;

    private String userId;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        progress.deleteAll();
        readings.deleteAll();
        MvcResult registered = Accounts.register(mvc, mailer, "ada@example.com", "secret123456");
        userId = json.readTree(registered.getResponse().getContentAsString()).at("/user/id").asText();
        token = Sessions.token(registered);
    }

    private ResultActions open(String courseId, String body) throws Exception {
        return mvc.perform(put("/api/progress/" + courseId).cookie(Sessions.cookie(token))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions open(String courseId, int section) throws Exception {
        return open(courseId, "{\"section\":" + section + "}");
    }

    private ResultActions roadmap() throws Exception {
        return mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(token)));
    }

    @Test
    void openingASectionRecordsItMarksItReadAndStartsTheCourse() throws Exception {
        open(COURSE, 2).andExpect(status().isOk())
                .andExpect(jsonPath("$.courseId").value(COURSE))
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.started").value(true))
                .andExpect(jsonPath("$.lastSection").value(2))
                .andExpect(jsonPath("$.readSections[0]").value(2))
                .andExpect(jsonPath("$.totalSections").value(4))
                .andExpect(jsonPath("$.allSectionsRead").value(false));

        CourseProgress saved = progress.findByUserIdAndCourseId(userId, COURSE).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(ProgressStatus.STARTED);
        assertThat(saved.getLastSection()).isEqualTo(2);
        assertThat(readingService.readSections(userId, COURSE)).containsExactly(2);
        roadmap().andExpect(jsonPath("$.steps[0].courses[0].status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.steps[0].courses[0].lastSection").value(2))
                .andExpect(jsonPath("$.steps[0].courses[0].sectionsRead").value(1))
                .andExpect(jsonPath("$.steps[0].courses[0].totalSections").value(4))
                .andExpect(jsonPath("$.steps[0].courses[1].lastSection").doesNotExist())
                .andExpect(jsonPath("$.resume.courseId").value(COURSE))
                .andExpect(jsonPath("$.resume.section").value(2));
    }

    @Test
    void everySectionChangeIsRecordedAndReadSectionsOnlyGrow() throws Exception {
        open(COURSE, 1);
        open(COURSE, 3);
        open(COURSE, 1).andExpect(jsonPath("$.lastSection").value(1))
                .andExpect(jsonPath("$.started").value(false))
                .andExpect(jsonPath("$.readSections.length()").value(2));
        roadmap().andExpect(jsonPath("$.resume.section").value(1))
                .andExpect(jsonPath("$.resume.sectionsRead").value(2))
                .andExpect(jsonPath("$.steps[0].courses[0].sectionsRead").value(2));
        assertThat(progress.findByUserId(userId)).hasSize(1);
    }

    @Test
    void readingAllSectionsUnlocksTheExam() throws Exception {
        for (int section = 1; section <= 3; section++) {
            open(COURSE, section);
        }
        open(COURSE, 4).andExpect(jsonPath("$.allSectionsRead").value(true));
        mvc.perform(get("/api/exams/" + COURSE).cookie(Sessions.cookie(token))).andExpect(status().isOk());
    }

    @Test
    void aValidatedCourseKeepsItsStatusAndIsNoLongerResumed() throws Exception {
        progressService.validateByExam(userId, COURSE);
        open(COURSE, 3).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VALIDATED"))
                .andExpect(jsonPath("$.started").value(false));
        CourseProgress saved = progress.findByUserIdAndCourseId(userId, COURSE).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(ProgressStatus.VALIDATED);
        assertThat(saved.getLastSection()).isEqualTo(3);
        roadmap().andExpect(jsonPath("$.steps[0].courses[0].lastSection").value(3))
                .andExpect(jsonPath("$.resume").doesNotExist());
    }

    @Test
    void validatingTheCourseKeepsTheLastSection() throws Exception {
        open(COURSE, 2);
        progressService.validateByExam(userId, COURSE);
        CourseProgress saved = progress.findByUserIdAndCourseId(userId, COURSE).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(ProgressStatus.VALIDATED);
        assertThat(saved.getLastSection()).isEqualTo(2);
    }

    @Test
    void invalidRequestsAreRejectedWithoutWriting() throws Exception {
        open(COURSE, "{}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.section").value("Section is required."));
        open(COURSE, 0).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.section").value("Section must be at least 1."));
        open(COURSE, 99).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Section not found."));
        open("ml-fundamentals", 1).andExpect(status().isForbidden());
        open("does-not-exist", 1).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Course not found."));
        assertThat(progress.findByUserId(userId)).isEmpty();
        assertThat(readings.findAll()).isEmpty();
    }

    @Test
    void requiresASession() throws Exception {
        mvc.perform(put("/api/progress/" + COURSE).contentType(MediaType.APPLICATION_JSON).content("{\"section\":1}"))
                .andExpect(status().isUnauthorized());
    }

    // --- Story #94 : une seule liste des sections lues ---

    @Test
    void theRoadmapCountsReadSectionsFromTheSingleReadingListAndTheCurrentSections() throws Exception {
        open(COURSE, 1).andExpect(status().isOk());
        // Lecture enregistrée hors de PUT /api/progress (ancien front, rejeu) et section qui n'existe plus
        // (contenu passé de 5 à 4 sections) : le nombre affiché suit la liste unique et le contenu actuel.
        mongo.updateFirst(Query.query(Criteria.where("_id").is(CourseReading.key(userId, COURSE))),
                new Update().addToSet("readSections").each(2, 3, 9), CourseReading.class);
        roadmap().andExpect(jsonPath("$.steps[0].courses[0].sectionsRead").value(3))
                .andExpect(jsonPath("$.steps[0].courses[0].totalSections").value(4))
                .andExpect(jsonPath("$.resume.sectionsRead").value(3));
        Document stored = mongo.findOne(Query.query(Criteria.where("userId").is(userId)), Document.class,
                "course_progress");
        assertThat(stored).doesNotContainKeys("sectionsRead", "totalSections");
    }

    @Test
    void theOldSectionCopiesAreRemovedByTheMigrationAndIgnored() throws Exception {
        open(COURSE, 2).andExpect(status().isOk());
        mongo.updateFirst(Query.query(Criteria.where("userId").is(userId)),
                new Update().set("sectionsRead", 4).set("totalSections", 5), "course_progress");
        roadmap().andExpect(jsonPath("$.steps[0].courses[0].sectionsRead").value(1))
                .andExpect(jsonPath("$.steps[0].courses[0].totalSections").value(4));

        assertThat(migration.migrate()).isEqualTo(1);
        assertThat(migration.migrate()).isZero(); // idempotente
        Document stored = mongo.findOne(Query.query(Criteria.where("userId").is(userId)), Document.class,
                "course_progress");
        assertThat(stored).doesNotContainKeys("sectionsRead", "totalSections").containsKey("lastSection");

        // Une copie revenue d'une vieille sauvegarde est effacée à la section suivante.
        mongo.updateFirst(Query.query(Criteria.where("userId").is(userId)),
                new Update().set("sectionsRead", 4), "course_progress");
        open(COURSE, 3).andExpect(status().isOk());
        assertThat(mongo.findOne(Query.query(Criteria.where("userId").is(userId)), Document.class,
                "course_progress")).doesNotContainKey("sectionsRead");
    }

    /** Story #94 : l'ancienne route de lecture d'une section n'existe plus (PUT /api/progress/{id} la remplace). */
    @Test
    void theOldSectionReadRouteIsGone() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/api/courses/" + COURSE + "/sections/1/read").cookie(Sessions.cookie(token)))
                .andExpect(status().is4xxClientError());
        assertThat(readings.findAll()).isEmpty();
        assertThat(progress.findAll()).isEmpty();
    }

    // --- Story #55 : la position de lecture est restaurée à la réouverture du cours ---

    private ResultActions course(String courseId) throws Exception {
        return mvc.perform(get("/api/courses/" + courseId).cookie(Sessions.cookie(token)));
    }

    @Test
    void theCourseIsReturnedWithTheSavedReadingPosition() throws Exception {
        course(COURSE).andExpect(status().isOk()).andExpect(jsonPath("$.lastSection").doesNotExist());
        open(COURSE, 3).andExpect(status().isOk());
        course(COURSE).andExpect(jsonPath("$.lastSection").value(3));
        open(COURSE, 2).andExpect(status().isOk());
        course(COURSE).andExpect(jsonPath("$.lastSection").value(2))
                .andExpect(jsonPath("$.readSections.length()").value(2));
    }

    @Test
    void aPositionOnASectionThatNoLongerExistsIsNotRestored() throws Exception {
        open(COURSE, 2).andExpect(status().isOk());
        mongo.updateFirst(Query.query(Criteria.where("userId").is(userId)),
                new Update().set("lastSection", 9), "course_progress");
        course(COURSE).andExpect(status().isOk()).andExpect(jsonPath("$.lastSection").doesNotExist());
    }

    @Test
    void theReadingPositionIsPerLearner() throws Exception {
        open(COURSE, 3).andExpect(status().isOk());
        MvcResult other = Accounts.register(mvc, mailer, "grace@example.com", "secret123456");
        mvc.perform(get("/api/courses/" + COURSE).cookie(Sessions.cookie(Sessions.token(other))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.lastSection").doesNotExist());
    }

    // --- Story #110 : le défilement DANS la section est enregistré et restauré ---

    @Test
    void theScrollPositionInsideTheSectionIsSavedAndRestored() throws Exception {
        open(COURSE, "{\"section\":2,\"scroll\":45}").andExpect(status().isOk())
                .andExpect(jsonPath("$.lastSection").value(2))
                .andExpect(jsonPath("$.lastSectionScroll").value(45));
        course(COURSE).andExpect(jsonPath("$.lastSection").value(2))
                .andExpect(jsonPath("$.lastSectionScroll").value(45));
        assertThat(progress.findByUserId(userId)).singleElement()
                .satisfies(p -> assertThat(p.getLastSectionScroll()).isEqualTo(45));
        // La lecture continue plus bas dans la même section.
        open(COURSE, "{\"section\":2,\"scroll\":80}").andExpect(status().isOk());
        course(COURSE).andExpect(jsonPath("$.lastSectionScroll").value(80));
        // Section ouverte sans défilement = haut de la section : l'ancien défilement est oublié.
        open(COURSE, 3).andExpect(status().isOk()).andExpect(jsonPath("$.lastSectionScroll").doesNotExist());
        course(COURSE).andExpect(jsonPath("$.lastSection").value(3))
                .andExpect(jsonPath("$.lastSectionScroll").doesNotExist());
    }

    @Test
    void anInvalidScrollIsRejectedWithoutWriting() throws Exception {
        open(COURSE, "{\"section\":1,\"scroll\":101}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.scroll").value("Scroll must be between 0 and 100."));
        open(COURSE, "{\"section\":1,\"scroll\":-1}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.scroll").exists());
        assertThat(progress.findByUserId(userId)).isEmpty();
    }

    @Test
    void theScrollOfASectionThatNoLongerExistsIsNotRestored() throws Exception {
        open(COURSE, "{\"section\":2,\"scroll\":60}").andExpect(status().isOk());
        mongo.updateFirst(Query.query(Criteria.where("userId").is(userId)),
                new Update().set("lastSection", 9), "course_progress");
        course(COURSE).andExpect(jsonPath("$.lastSection").doesNotExist())
                .andExpect(jsonPath("$.lastSectionScroll").doesNotExist());
    }

    // --- Story #112 : ancre de lecture (bloc + empreinte + décalage dans le bloc) ---

    @Test
    void theReadingAnchorIsSavedRestoredAndForgottenWithItsSection() throws Exception {
        open(COURSE, "{\"section\":2,\"scroll\":45,\"block\":7,\"blockKey\":\"00ff12ab\",\"blockOffset\":30}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lastSectionAnchor.block").value(7))
                .andExpect(jsonPath("$.lastSectionAnchor.key").value("00ff12ab"))
                .andExpect(jsonPath("$.lastSectionAnchor.offset").value(30));
        course(COURSE).andExpect(jsonPath("$.lastSectionScroll").value(45))
                .andExpect(jsonPath("$.lastSectionAnchor.block").value(7))
                .andExpect(jsonPath("$.lastSectionAnchor.key").value("00ff12ab"))
                .andExpect(jsonPath("$.lastSectionAnchor.offset").value(30));
        assertThat(progress.findByUserId(userId)).singleElement().satisfies(p -> {
            assertThat(p.getLastSectionBlock()).isEqualTo(7);
            assertThat(p.getLastSectionBlockKey()).isEqualTo("00ff12ab");
            assertThat(p.getLastSectionBlockOffset()).isEqualTo(30);
        });
        // Ancre sans empreinte ni décalage : haut du bloc ; l'ancienne empreinte est oubliée.
        open(COURSE, "{\"section\":2,\"block\":3}").andExpect(status().isOk());
        course(COURSE).andExpect(jsonPath("$.lastSectionAnchor.block").value(3))
                .andExpect(jsonPath("$.lastSectionAnchor.key").doesNotExist())
                .andExpect(jsonPath("$.lastSectionAnchor.offset").value(0));
        // Section ouverte sans ancre : ancre effacée.
        open(COURSE, 3).andExpect(status().isOk()).andExpect(jsonPath("$.lastSectionAnchor").doesNotExist());
        course(COURSE).andExpect(jsonPath("$.lastSectionAnchor").doesNotExist());
        // Section disparue : ancre perdue avec elle.
        open(COURSE, "{\"section\":2,\"block\":5}").andExpect(status().isOk());
        mongo.updateFirst(Query.query(Criteria.where("userId").is(userId)),
                new Update().set("lastSection", 9), "course_progress");
        course(COURSE).andExpect(jsonPath("$.lastSectionAnchor").doesNotExist());
    }

    @Test
    void anInvalidReadingAnchorIsRejectedWithoutWriting() throws Exception {
        open(COURSE, "{\"section\":1,\"block\":-1}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.block").exists());
        open(COURSE, "{\"section\":1,\"block\":2,\"blockOffset\":101}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.blockOffset").value("Block offset must be between 0 and 100."));
        open(COURSE, "{\"section\":1,\"block\":2,\"blockKey\":\"<script>\"}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.blockKey").value("Block key must be 8 hexadecimal digits."));
        assertThat(progress.findByUserId(userId)).isEmpty();
    }
}
