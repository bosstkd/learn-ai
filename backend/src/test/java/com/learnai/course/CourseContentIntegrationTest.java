package com.learnai.course;

import com.learnai.support.Accounts;
import com.learnai.support.RecordingMailer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.auth.RegisterRequest;
import com.learnai.roadmap.CourseRepository;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import com.learnai.roadmap.RoadmapDefinition;
import com.learnai.roadmap.RoadmapSeeder;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.hamcrest.Matchers;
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

@SpringBootTest
@AutoConfigureMockMvc
class CourseContentIntegrationTest {

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private RecordingMailer mailer;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CourseRepository courseRepository;

    @Autowired
    private CourseContentRepository contentRepository;

    @Autowired
    private CourseContentSeeder seeder;

    @Autowired
    private RoadmapSeeder roadmapSeeder;

    private String token;

    @BeforeEach
    void setUp() throws Exception {
        userRepository.deleteAll();
        MvcResult registered = Accounts.register(mvc, mailer, "ada@example.com", "secret123456");
        String body = registered.getResponse().getContentAsString();
        token = Sessions.token(registered);
    }

    @Test
    void courseIsReturnedWithItsMarkdownSectionsAndDurations() throws Exception {
        mvc.perform(get("/api/courses/python-basics").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Python Basics"))
                .andExpect(jsonPath("$.durationMinutes").value(Matchers.greaterThan(0)))
                .andExpect(jsonPath("$.readingMinutes").doesNotExist())
                .andExpect(jsonPath("$.sections.length()").value(4))
                .andExpect(jsonPath("$.sections[0].order").value(1))
                .andExpect(jsonPath("$.sections[0].title").value("Why Python for AI engineering"))
                .andExpect(jsonPath("$.sections[0].markdown").value(Matchers.containsString("```python")))
                .andExpect(jsonPath("$.sections[0].wordCount").value(Matchers.lessThanOrEqualTo(800)))
                .andExpect(jsonPath("$.sections[0].readingMinutes").value(Matchers.lessThanOrEqualTo(5)));
    }

    @Test
    void courseDurationIsComputedFromItsContentOnly() throws Exception {
        // Une seule source : la somme des temps de lecture des sections, identique dans la roadmap et le cours.
        String roadmap = mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(token)))
                .andReturn().getResponse().getContentAsString();
        com.fasterxml.jackson.databind.JsonNode steps = new ObjectMapper().readTree(roadmap).get("steps");
        int checked = 0;
        for (com.fasterxml.jackson.databind.JsonNode step : steps) {
            for (com.fasterxml.jackson.databind.JsonNode course : step.get("courses")) {
                CourseContent content = contentRepository.findById(course.get("id").asText()).orElseThrow();
                int expected = content.getSections().stream().mapToInt(CourseSection::readingMinutes).sum();
                assertThat(course.get("durationMinutes").asInt()).as(content.getId()).isEqualTo(expected).isPositive();
                checked++;
            }
        }
        assertThat(checked).isEqualTo(25);
        int pythonBasics = contentRepository.findById("python-basics").orElseThrow().getDurationMinutes();
        mvc.perform(get("/api/courses/python-basics").cookie(Sessions.cookie(token)))
                .andExpect(jsonPath("$.durationMinutes").value(pythonBasics));
    }

    @Test
    void roadmapFileCannotDeclareADuration() throws Exception {
        RoadmapDefinition base = roadmapSeeder.readDefault();
        RoadmapDefinition.StepDefinition first = base.steps().get(0);
        RoadmapDefinition withDuration = new RoadmapDefinition(base.id(), base.title(), base.description(),
                List.of(new RoadmapDefinition.StepDefinition(first.id(), first.title(), first.description(),
                        List.of(new RoadmapDefinition.CourseDefinition("python-basics", "Python Basics", "s", 45)))));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> roadmapSeeder.load(withDuration))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("computed from its content");
        assertThat(courseRepository.existsById("python-data-structures")).as("nothing written").isTrue();
        assertThat(new String(new org.springframework.core.io.ClassPathResource("roadmap/ai-engineer.json")
                .getInputStream().readAllBytes())).doesNotContain("durationMinutes");
    }

    @Test
    void everySeededContentMatchesACourseAndRespectsTheSectionLimit() throws Exception {
        Map<String, String> files = seeder.readDefault();
        assertThat(files).containsKeys("python-basics", "python-data-structures", "python-oop-and-modules",
                "python-numpy-pandas", "math-linear-algebra");
        for (Map.Entry<String, String> file : files.entrySet()) {
            assertThat(courseRepository.existsById(file.getKey())).as(file.getKey()).isTrue();
            assertThat(EnglishText.problems(file.getValue())).as("%s is in English", file.getKey()).isEmpty();
        }
        for (CourseContent content : contentRepository.findAll()) {
            assertThat(content.getSections()).isNotEmpty().allSatisfy(s -> {
                assertThat(s.wordCount()).isBetween(1, CourseMarkdown.MAX_SECTION_WORDS);
                assertThat(s.readingMinutes()).isBetween(1, 5);
            });
        }
    }

    @Test
    void everyCourseOfTheRoadmapHasWrittenContent() throws Exception {
        assertThat(roadmapSeeder.readDefault().steps().stream().mapToInt(s -> s.courses().size()).sum()).isEqualTo(25);
        // Toutes les roadmaps des fichiers de chargement (une roadmap ajoutée exige le contenu de ses cours).
        List<String> courseIds = roadmapSeeder.readAll().stream().flatMap(r -> r.steps().stream())
                .flatMap(s -> s.courses().stream()).map(RoadmapDefinition.CourseDefinition::id).toList();
        assertThat(seeder.readDefault().keySet()).containsExactlyInAnyOrderElementsOf(courseIds);
        for (String id : courseIds) {
            assertThat(contentRepository.findById(id)).as(id).get()
                    .satisfies(c -> assertThat(c.getSections()).hasSizeGreaterThanOrEqualTo(3));
        }
        mvc.perform(get("/api/courses/python-basics").cookie(Sessions.cookie(token)))
                .andExpect(jsonPath("$.sections").isNotEmpty());
    }

    @Test
    void roadmapTextsAreInEnglish() throws Exception {
        RoadmapDefinition roadmap = roadmapSeeder.readDefault();
        StringBuilder text = new StringBuilder(roadmap.title()).append(". ").append(roadmap.description());
        roadmap.steps().forEach(s -> {
            text.append(' ').append(s.title()).append(". ").append(s.description());
            s.courses().forEach(c -> text.append(' ').append(c.title()).append(". ").append(c.summary()));
        });
        assertThat(EnglishText.problems(text.toString()))
                .filteredOn(p -> !p.startsWith("too few English")).isEmpty();
    }

    @Test
    void seedingIsIdempotentAndRemovesDeletedContent() throws Exception {
        Map<String, String> defaults = seeder.readDefault();
        try {
            seeder.load(Map.of("python-basics", "## Only\nShort text."));
            assertThat(contentRepository.findAll()).extracting(CourseContent::getId).containsExactly("python-basics");
            mvc.perform(get("/api/courses/python-basics").cookie(Sessions.cookie(token)))
                    .andExpect(jsonPath("$.sections.length()").value(1))
                    .andExpect(jsonPath("$.durationMinutes").value(1));
            // Le cache de structure est vidé : la roadmap affiche la nouvelle durée.
            mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(token)))
                    .andExpect(jsonPath("$.steps[0].courses[0].durationMinutes").value(1));
        } finally {
            seeder.load(defaults);
        }
        seeder.load(defaults);
        Set<String> ids = contentRepository.findAll().stream().map(CourseContent::getId).collect(Collectors.toSet());
        assertThat(ids).isEqualTo(defaults.keySet());
    }

    @Test
    void accessibleCourseWithoutWrittenContentHasNoSections() throws Exception {
        Map<String, String> defaults = seeder.readDefault();
        try {
            seeder.load(Map.of());
            mvc.perform(get("/api/courses/python-basics").cookie(Sessions.cookie(token)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.sections").isEmpty())
                    .andExpect(jsonPath("$.durationMinutes").value(0));
        } finally {
            seeder.load(defaults);
        }
    }

    @Test
    void lockedCourseStillReturns403WithoutContent() throws Exception {
        mvc.perform(get("/api/courses/math-linear-algebra").cookie(Sessions.cookie(token)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.sections").doesNotExist());
    }

    @Test
    void courseImagesArePublicStaticAssets() throws Exception {
        mvc.perform(get("/api/courses/assets/vector-addition.svg"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("image/svg+xml"))
                .andExpect(header().string("Cache-Control", Matchers.containsString("max-age=3600")));
        mvc.perform(get("/api/courses/assets/missing.svg")).andExpect(status().isNotFound());
    }
}
