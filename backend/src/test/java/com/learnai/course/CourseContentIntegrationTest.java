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
    private com.learnai.i18n.ContentTranslations translations;

    @Autowired
    private RoadmapSeeder roadmapSeeder;

    @Autowired
    private com.learnai.exam.ExamCatalog examCatalog;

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
                // Relecture de la version actuelle (registre livré) : assistée par IA, en attente d'un expert.
                .andExpect(jsonPath("$.review.kind").value("AI_ASSISTED"))
                .andExpect(jsonPath("$.review.reviewedAt").value(Matchers.matchesPattern("\\d{4}-\\d{2}-\\d{2}")))
                .andExpect(jsonPath("$.sections.length()").value(4))
                .andExpect(jsonPath("$.sections[0].order").value(1))
                .andExpect(jsonPath("$.sections[0].title").value("Why Python for AI engineering"))
                .andExpect(jsonPath("$.sections[0].markdown").value(Matchers.containsString("```python")))
                .andExpect(jsonPath("$.sections[0].wordCount").value(Matchers.lessThanOrEqualTo(800)))
                .andExpect(jsonPath("$.sections[0].readingMinutes").value(Matchers.lessThanOrEqualTo(5)))
                // Story #26 : l'encadré de fin de section est exposé à part, hors du Markdown.
                .andExpect(jsonPath("$.sections[0].keyTakeaways.length()").value(Matchers.both(
                        Matchers.greaterThanOrEqualTo(3)).and(Matchers.lessThanOrEqualTo(5))))
                .andExpect(jsonPath("$.sections[0].keyTakeaways[0]").value(Matchers.not(Matchers.emptyString())))
                .andExpect(jsonPath("$.sections[0].markdown").value(Matchers.not(Matchers.containsString("Key takeaways"))))
                // Story #41 : résumé de la leçon, hors des sections.
                .andExpect(jsonPath("$.lessonSummary.length()").value(4))
                .andExpect(jsonPath("$.lessonSummary[0]").value(Matchers.startsWith("Python is the glue")))
                .andExpect(jsonPath("$.sections[0].markdown").value(Matchers.not(Matchers.containsString("Lesson summary"))));
    }

    /** Story #94 : le récapitulatif ne renvoie que les titres et points clés, sans le Markdown des sections. */
    @Test
    void takeawaysAreServedWithoutTheMarkdownOfTheSections() throws Exception {
        List<CourseSection> sections = contentRepository.findById("python-basics").orElseThrow().getSections();
        MvcResult full = mvc.perform(get("/api/courses/python-basics").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk()).andReturn();
        MvcResult recap = mvc.perform(get("/api/courses/python-basics/takeaways").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("python-basics"))
                .andExpect(jsonPath("$.stepTitle").isNotEmpty())
                .andExpect(jsonPath("$.status").value("AVAILABLE"))
                .andExpect(jsonPath("$.readSections").isEmpty())
                .andExpect(jsonPath("$.sections", Matchers.hasSize(sections.size())))
                .andExpect(jsonPath("$.sections[0].order").value(sections.get(0).order()))
                .andExpect(jsonPath("$.sections[0].title").value(sections.get(0).title()))
                .andExpect(jsonPath("$.sections[0].keyTakeaways",
                        Matchers.contains(sections.get(0).keyTakeaways().toArray())))
                .andExpect(jsonPath("$.sections[0].markdown").doesNotExist())
                .andExpect(jsonPath("$.sections[0].wordCount").doesNotExist())
                // Story #41 : le résumé de la leçon, consultable depuis la fiche du module.
                .andExpect(jsonPath("$.lessonSummary", Matchers.contains(contentRepository.findById("python-basics")
                        .orElseThrow().getLessonSummary().toArray())))
                .andReturn();
        // Nettement plus léger que le cours complet.
        assertThat(recap.getResponse().getContentAsString().length())
                .isLessThan(full.getResponse().getContentAsString().length() / 2);
        // Mêmes contrôles que le cours ; consulter le récapitulatif ne marque rien comme lu.
        mvc.perform(get("/api/courses/ml-fundamentals/takeaways").cookie(Sessions.cookie(token)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.missingPrerequisites").isNotEmpty());
        mvc.perform(get("/api/courses/nope/takeaways").cookie(Sessions.cookie(token)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/courses/python-basics/takeaways")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/courses/python-basics").cookie(Sessions.cookie(token)))
                .andExpect(jsonPath("$.readSections").isEmpty());
    }

    @Test
    void courseDurationAddsReadingPracticeAndExam() throws Exception {
        // Durée = lecture (sections) + pratique (exemples de code) + examen (questions), identique dans la roadmap
        // et sur la page du cours.
        String roadmap = mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(token)))
                .andReturn().getResponse().getContentAsString();
        com.fasterxml.jackson.databind.JsonNode steps = new ObjectMapper().readTree(roadmap).get("steps");
        int checked = 0;
        for (com.fasterxml.jackson.databind.JsonNode step : steps) {
            for (com.fasterxml.jackson.databind.JsonNode course : step.get("courses")) {
                CourseContent content = contentRepository.findById(course.get("id").asText()).orElseThrow();
                int reading = content.getSections().stream().mapToInt(CourseSection::readingMinutes).sum();
                int practice = CourseMarkdown.practiceMinutes(content.getSections());
                // Un passage pose questionsPerAttempt() questions tirées de la banque (story #88), pas toute la banque.
                int exam = examCatalog.find(content.getId()).orElseThrow().questionsPerAttempt()
                        * com.learnai.exam.ExamDefinition.MINUTES_PER_QUESTION;
                com.fasterxml.jackson.databind.JsonNode duration = course.get("duration");
                assertThat(duration.get("readingMinutes").asInt()).as(content.getId()).isEqualTo(reading).isPositive();
                assertThat(duration.get("practiceMinutes").asInt()).as(content.getId()).isEqualTo(practice);
                assertThat(duration.get("examMinutes").asInt()).as(content.getId()).isEqualTo(exam).isPositive();
                assertThat(course.get("durationMinutes").asInt()).as(content.getId()).isEqualTo(reading + practice + exam);
                checked++;
            }
        }
        assertThat(checked).isEqualTo(25);
        CourseContent pythonBasics = contentRepository.findById("python-basics").orElseThrow();
        assertThat(pythonBasics.getPracticeMinutes()).as("python-basics has code examples").isPositive();
        int total = pythonBasics.getDurationMinutes() + pythonBasics.getPracticeMinutes()
                + examCatalog.find("python-basics").orElseThrow().estimatedMinutes();
        mvc.perform(get("/api/courses/python-basics").cookie(Sessions.cookie(token)))
                .andExpect(jsonPath("$.durationMinutes").value(total))
                .andExpect(jsonPath("$.duration.readingMinutes").value(pythonBasics.getDurationMinutes()))
                .andExpect(jsonPath("$.duration.practiceMinutes").value(pythonBasics.getPracticeMinutes()))
                .andExpect(jsonPath("$.duration.examMinutes").value(com.learnai.exam.ExamDefinition.QUESTIONS_PER_ATTEMPT * com.learnai.exam.ExamDefinition.MINUTES_PER_QUESTION));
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
            assertThat(EnglishText.problems(file.getValue(), EnglishText.exceptionsFor(file.getKey())))
                    .as("%s is in English", file.getKey()).isEmpty();
        }
        for (CourseContent content : contentRepository.findAll()) {
            // Story #41 : chaque leçon livrée a un résumé de 3 à 5 points.
            assertThat(content.getLessonSummary()).as("lesson summary of %s", content.getId())
                    .hasSizeBetween(CourseMarkdown.MIN_SUMMARY_POINTS, CourseMarkdown.MAX_SUMMARY_POINTS)
                    .allSatisfy(point -> assertThat(point).isNotBlank());
            assertThat(content.getSections()).isNotEmpty().allSatisfy(s -> {
                assertThat(s.wordCount()).isBetween(1, CourseMarkdown.MAX_SECTION_WORDS);
                assertThat(s.readingMinutes()).isBetween(1, 5);
                // Story #26 : chaque section se termine par 3 à 5 points clés ; plus de section « Key takeaways ».
                assertThat(s.keyTakeaways()).as("%s / %s", content.getId(), s.title())
                        .hasSizeBetween(CourseMarkdown.MIN_KEY_TAKEAWAYS, CourseMarkdown.MAX_KEY_TAKEAWAYS)
                        .allSatisfy(point -> assertThat(point).isNotBlank());
                assertThat(s.title()).isNotEqualToIgnoringCase(CourseMarkdown.KEY_TAKEAWAYS_HEADING);
            });
        }
    }

    @Test
    void everyEnglishExceptionIsStillUsed() throws Exception {
        // Une exception de langue (english-exceptions.properties) vise un cours existant et un mot de sa prose.
        Map<String, String> files = seeder.readDefault();
        EnglishText.exceptions().forEach((courseId, words) -> {
            assertThat(files).as("exception for unknown course " + courseId).containsKey(courseId);
            StringBuilder text = new StringBuilder(files.get(courseId));
            examCatalog.find(courseId).ifPresent(exam -> exam.questions().forEach(q -> {
                text.append('\n').append(q.prompt()).append('\n').append(q.explanation());
                q.options().forEach(o -> text.append('\n').append(o.label()));
            }));
            List<String> used = EnglishText.words(EnglishText.prose(text.toString()));
            assertThat(used).as("exceptions of " + courseId + " still used").containsAll(words);
        });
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
        // story #131 : contenu anglais de test sans sa traduction livrée (qui ne lui correspond pas)
        org.springframework.test.util.ReflectionTestUtils.setField(seeder, "translations",
                com.learnai.i18n.ContentTranslations.none());
        try {
            seeder.load(Map.of("python-basics", "### Lesson summary\n- A.\n- B.\n- C.\n"
                    + "## Only\nShort text.\n### Key takeaways\n- One.\n- Two.\n- Three.\n"));
            assertThat(contentRepository.findAll()).extracting(CourseContent::getId).containsExactly("python-basics");
            mvc.perform(get("/api/courses/python-basics").cookie(Sessions.cookie(token)))
                    .andExpect(jsonPath("$.sections.length()").value(1))
                    .andExpect(jsonPath("$.duration.readingMinutes").value(1))
                    .andExpect(jsonPath("$.duration.practiceMinutes").value(0))
                    .andExpect(jsonPath("$.durationMinutes").value(1 + com.learnai.exam.ExamDefinition.QUESTIONS_PER_ATTEMPT * com.learnai.exam.ExamDefinition.MINUTES_PER_QUESTION)); // + examen de 5 questions
            // Le cache de structure est vidé : la roadmap affiche la nouvelle durée.
            mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(token)))
                    .andExpect(jsonPath("$.steps[0].courses[0].durationMinutes").value(1 + com.learnai.exam.ExamDefinition.QUESTIONS_PER_ATTEMPT * com.learnai.exam.ExamDefinition.MINUTES_PER_QUESTION));
        } finally {
            org.springframework.test.util.ReflectionTestUtils.setField(seeder, "translations", translations);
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
                    .andExpect(jsonPath("$.duration.readingMinutes").value(0))
                    .andExpect(jsonPath("$.duration.examMinutes").value(com.learnai.exam.ExamDefinition.QUESTIONS_PER_ATTEMPT * com.learnai.exam.ExamDefinition.MINUTES_PER_QUESTION))
                    .andExpect(jsonPath("$.durationMinutes").value(com.learnai.exam.ExamDefinition.QUESTIONS_PER_ATTEMPT * com.learnai.exam.ExamDefinition.MINUTES_PER_QUESTION)); // seul l'examen reste à estimer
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
