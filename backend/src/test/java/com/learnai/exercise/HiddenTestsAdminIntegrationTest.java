package com.learnai.exercise;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.course.CourseContentRepository;
import com.learnai.course.CourseReading;
import com.learnai.course.CourseReadingRepository;
import com.learnai.course.CourseSection;
import com.learnai.i18n.LocalizedText;
import com.learnai.support.Accounts;
import com.learnai.support.AdminContextIntegrationTest;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Story #249 : tests CACHÉS d'un exercice saisis dans l'administration : lecture/écriture réservées aux
 * administrateurs (apprenant 403), ajout/modification/ordre/suppression, refus bilingue codé (sans nom, sans code,
 * en double), exercice sans tests cachés lisible, et JAMAIS exposés par une route apprenant.
 */
class HiddenTestsAdminIntegrationTest extends AdminContextIntegrationTest {

    private static final String COURSE = "python-data-structures";
    private static final String PATH = "/api/admin/exercises/" + COURSE + "/hidden-tests";
    private static final String SECRET_NAME = "secret_hidden_probe";
    private static final String SECRET_CODE = "def test_secret_hidden_probe():\n    assert word_frequencies('zz') == {'zz': 1}\n";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private RecordingMailer mailer;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private UserRepository users;
    @Autowired
    private ExerciseHiddenTestsRepository hidden;
    @Autowired
    private ExerciseHiddenTestsStore store;
    @Autowired
    private CodeExerciseService service;
    @Autowired
    private CourseContentRepository contents;
    @Autowired
    private CourseReadingRepository readings;
    @Autowired
    private ExerciseHiddenTestsMigration migration;

    private Cookie admin;
    private Cookie learner;
    private String learnerId;
    private CodeRunner original;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        hidden.deleteAll();
        readings.deleteAll();
        admin = Sessions.cookie(Sessions.token(Accounts.register(mvc, mailer, "admin@example.com", "secret123456")));
        var registered = Accounts.register(mvc, mailer, "hidden-learner@example.com", "secret123456");
        learner = Sessions.cookie(Sessions.token(registered));
        learnerId = json.readTree(registered.getResponse().getContentAsString()).at("/user/id").asText();
        original = service.useRunner(new CodeExerciseIntegrationTest.FakeRunner());
    }

    @AfterEach
    void restore() {
        service.useRunner(original);
        hidden.deleteAll();
        migration.migrate();
    }

    private static Map<String, Object> hiddenTest(String name, String en, String fr, String code) {
        Map<String, Object> test = new HashMap<>();
        test.put("name", name);
        test.put("labelEn", en);
        test.put("labelFr", fr);
        test.put("code", code);
        return test;
    }

    private ResultActions send(MockHttpServletRequestBuilder request, Cookie who, Object body) throws Exception {
        return mvc.perform(request.cookie(who).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body)));
    }

    private JsonNode read(Cookie who) throws Exception {
        return json.readTree(mvc.perform(get(PATH).cookie(who)).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString());
    }

    private ResultActions save(String fingerprint, List<Map<String, Object>> tests) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("fingerprint", fingerprint);
        body.put("hiddenTests", tests);
        return send(put(PATH), admin, body);
    }

    private String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString();
    }

    @Test
    void anExerciseWithoutHiddenTestsIsReadableAndEditable() throws Exception {
        // ni document (exercice antérieur à la story), ni erreur
        JsonNode view = read(admin);
        assertThat(view.path("exerciseId").asText()).isEqualTo("word-frequencies");
        assertThat(view.path("hiddenTests")).isEmpty();
        assertThat(view.path("tests")).isNotEmpty();
        // après la migration : liste vide stockée
        assertThat(migration.migrate()).isGreaterThan(0);
        assertThat(hidden.findById(COURSE).orElseThrow().hiddenTests()).isEmpty();
        assertThat(migration.migrate()).as("idempotente").isZero();
        assertThat(read(admin).path("fingerprint").asText()).isEqualTo(view.path("fingerprint").asText());
        save(view.path("fingerprint").asText(), List.of(hiddenTest("empty_text", "Empty text", null,
                "def test_empty_text():\n    assert word_frequencies('') == {}\n"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.hiddenTests[0].name").value("empty_text"));
        mvc.perform(get("/api/admin/exercises").cookie(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.courseId=='" + COURSE + "')].hiddenTests").value(1));
    }

    @Test
    void anAdminAddsEditsReordersAndRemovesHiddenTests() throws Exception {
        String fp = read(admin).path("fingerprint").asText();
        JsonNode saved = json.readTree(body(save(fp, List.of(
                hiddenTest(" empty_text ", "Empty text", "Texte vide",
                        "def test_empty_text():\n    assert word_frequencies('') == {}\n"),
                hiddenTest("case", "Upper and lower case", null,
                        "def test_case():\n    assert word_frequencies('A a') == {'a': 2}\n")))
                .andExpect(status().isOk())));
        assertThat(saved.path("hiddenTests")).hasSize(2);
        assertThat(saved.at("/hiddenTests/0/name").asText()).isEqualTo("empty_text");
        assertThat(saved.at("/hiddenTests/0/labelFr").asText()).isEqualTo("Texte vide");
        assertThat(saved.at("/hiddenTests/1/labelFr").isNull()).isTrue();
        assertThat(saved.path("updatedBy").asText()).isEqualTo("admin@example.com");
        // stockés sur l'exercice (modèle), libellé bilingue, code non traduit
        CodeExercise exercise = store.find(COURSE).orElseThrow();
        assertThat(exercise.hiddenTests()).extracting(CodeExercise.HiddenTest::name).containsExactly("empty_text", "case");
        assertThat(exercise.hiddenTests().get(0).label()).isEqualTo(new LocalizedText("Empty text", "Texte vide"));

        // modification + nouvel ordre
        List<Map<String, Object>> next = new ArrayList<>(List.of(
                hiddenTest("case", "Case is ignored", "La casse est ignorée",
                        "def test_case():\n    assert word_frequencies('A a') == {'a': 2}\n"),
                hiddenTest("empty_text", "Empty text", "Texte vide",
                        "def test_empty_text():\n    assert word_frequencies('') == {}\n")));
        saved = json.readTree(body(save(saved.path("fingerprint").asText(), next).andExpect(status().isOk())));
        assertThat(saved.at("/hiddenTests/0/name").asText()).isEqualTo("case");
        assertThat(saved.at("/hiddenTests/0/labelEn").asText()).isEqualTo("Case is ignored");

        // ancienne empreinte => 409
        save(fp, List.of()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EXERCISE_HIDDEN_TESTS_STALE"));

        // suppression
        saved = json.readTree(body(save(saved.path("fingerprint").asText(), next.subList(1, 2))
                .andExpect(status().isOk())));
        assertThat(saved.path("hiddenTests")).hasSize(1);
        assertThat(saved.at("/hiddenTests/0/name").asText()).isEqualTo("empty_text");
    }

    @Test
    void aTestWithoutNameWithoutCodeOrDuplicatedIsRefusedWithCodedMessages() throws Exception {
        String fp = read(admin).path("fingerprint").asText();
        save(fp, List.of(hiddenTest("", "Label", null, ""))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("EXERCISE_HIDDEN_TESTS_INVALID"))
                .andExpect(jsonPath("$.message").value("Invalid hidden tests."))
                .andExpect(jsonPath("$.fieldCodes['hiddenTests[0].name']").value("EXERCISE_HIDDEN_TEST_NAME_REQUIRED"))
                .andExpect(jsonPath("$.fieldCodes['hiddenTests[0].code']").value("EXERCISE_HIDDEN_TEST_CODE_REQUIRED"))
                .andExpect(jsonPath("$.errors['hiddenTests[0].name']").value("Enter the technical name of the test."));
        String code = "def test_a():\n    assert True\n";
        save(fp, List.of(hiddenTest("a", "A", null, code), hiddenTest("a", "B", null, code)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldCodes['hiddenTests[1].name']").value("EXERCISE_HIDDEN_TEST_NAME_DUPLICATE"))
                .andExpect(jsonPath("$.fieldCodes['hiddenTests[1].code']").value("EXERCISE_HIDDEN_TEST_CODE_DUPLICATE"));
        Map<String, Object> missingList = new HashMap<>();
        missingList.put("fingerprint", fp);
        send(put(PATH), admin, missingList).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldCodes.hiddenTests").value("FIELD_REQUIRED"));
        assertThat(hidden.findById(COURSE)).isEmpty();
        mvc.perform(get("/api/admin/exercises/python-numpy-pandas/hidden-tests").cookie(admin))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CODE_EXERCISE_NOT_FOUND"));
    }

    @Test
    void onlyAnAdministratorReadsOrWritesHiddenTests() throws Exception {
        mvc.perform(get("/api/admin/exercises")).andExpect(status().isUnauthorized());
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/exercises").cookie(learner)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        mvc.perform(get(PATH).cookie(learner)).andExpect(status().isForbidden());
        send(put(PATH), learner, Map.of("fingerprint", "x", "hiddenTests", List.of()))
                .andExpect(status().isForbidden());
        assertThat(hidden.findById(COURSE)).isEmpty();
    }

    @Test
    void noLearnerRouteExposesTheNameOrTheCodeOfAHiddenTest() throws Exception {
        save(read(admin).path("fingerprint").asText(), List.of(hiddenTest(SECRET_NAME, "Secret label EN",
                "Libellé secret FR", SECRET_CODE))).andExpect(status().isOk());
        List<Integer> orders = contents.findById(COURSE).orElseThrow().getSections().stream()
                .map(CourseSection::order).toList();
        readings.save(new CourseReading(CourseReading.key(learnerId, COURSE), learnerId, COURSE, orders,
                Instant.now()));

        List<String> bodies = new ArrayList<>();
        bodies.add(body(mvc.perform(get("/api/exams/" + COURSE + "/exercise").cookie(learner))
                .andExpect(status().isOk())));
        bodies.add(body(mvc.perform(get("/api/exams/" + COURSE + "/exercise").cookie(learner)
                .header("X-Content-Language", "fr")).andExpect(status().isOk())));
        bodies.add(body(mvc.perform(get("/api/exams/" + COURSE).cookie(learner)).andExpect(status().isOk())));
        bodies.add(body(send(post("/api/exams/" + COURSE + "/exercise/runs"), learner, Map.of("code", "x = 1\n"))
                .andExpect(status().isOk())));
        bodies.add(body(mvc.perform(get("/api/roadmap").cookie(learner)).andExpect(status().isOk())));
        bodies.add(body(mvc.perform(get("/api/courses/" + COURSE).cookie(learner)).andExpect(status().isOk())));
        for (String body : bodies) {
            assertThat(body).doesNotContain(SECRET_NAME).doesNotContain("word_frequencies('zz')")
                    .doesNotContain("Secret label EN").doesNotContain("hiddenTests");
        }
        // le modèle lui-même ne sérialise jamais ses tests cachés
        String serialized = json.writeValueAsString(store.find(COURSE).orElseThrow());
        assertThat(serialized).doesNotContain("hiddenTests").doesNotContain(SECRET_NAME);
    }
}
