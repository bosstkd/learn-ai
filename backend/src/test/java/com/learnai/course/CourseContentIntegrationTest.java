package com.learnai.course;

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
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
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

    /** Mots-outils français : leur présence trahirait un contenu non rédigé en anglais. */
    private static final Pattern FRENCH_WORDS =
            Pattern.compile("\\b(le|les|une|est|avec|pour|dans|nous|vous|cours)\\b", Pattern.CASE_INSENSITIVE);

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private MockMvc mvc;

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

    private String token;

    @BeforeEach
    void setUp() throws Exception {
        userRepository.deleteAll();
        MvcResult registered = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RegisterRequest("ada@example.com", "secret123456"))))
                .andReturn();
        String body = registered.getResponse().getContentAsString();
        token = Sessions.token(registered);
    }

    @Test
    void courseIsReturnedWithItsMarkdownSectionsAndDurations() throws Exception {
        mvc.perform(get("/api/courses/python-basics").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Python Basics"))
                .andExpect(jsonPath("$.durationMinutes").value(45))
                .andExpect(jsonPath("$.readingMinutes").value(Matchers.greaterThan(0)))
                .andExpect(jsonPath("$.sections.length()").value(4))
                .andExpect(jsonPath("$.sections[0].order").value(1))
                .andExpect(jsonPath("$.sections[0].title").value("Why Python for AI engineering"))
                .andExpect(jsonPath("$.sections[0].markdown").value(Matchers.containsString("```python")))
                .andExpect(jsonPath("$.sections[0].wordCount").value(Matchers.lessThanOrEqualTo(800)))
                .andExpect(jsonPath("$.sections[0].readingMinutes").value(Matchers.lessThanOrEqualTo(5)));
    }

    @Test
    void everySeededContentMatchesACourseAndRespectsTheSectionLimit() throws Exception {
        Map<String, String> files = seeder.readDefault();
        assertThat(files).containsKeys("python-basics", "python-data-structures", "python-oop-and-modules",
                "python-numpy-pandas", "math-linear-algebra");
        for (Map.Entry<String, String> file : files.entrySet()) {
            assertThat(courseRepository.existsById(file.getKey())).as(file.getKey()).isTrue();
            assertThat(FRENCH_WORDS.matcher(file.getValue()).find()).as("%s is in English", file.getKey()).isFalse();
        }
        for (CourseContent content : contentRepository.findAll()) {
            assertThat(content.getSections()).isNotEmpty().allSatisfy(s -> {
                assertThat(s.wordCount()).isBetween(1, CourseMarkdown.MAX_SECTION_WORDS);
                assertThat(s.readingMinutes()).isBetween(1, 5);
            });
        }
    }

    @Test
    void seedingIsIdempotentAndRemovesDeletedContent() throws Exception {
        Map<String, String> defaults = seeder.readDefault();
        try {
            seeder.load(Map.of("python-basics", "## Only\nShort text."));
            assertThat(contentRepository.findAll()).extracting(CourseContent::getId).containsExactly("python-basics");
            mvc.perform(get("/api/courses/python-basics").cookie(Sessions.cookie(token)))
                    .andExpect(jsonPath("$.sections.length()").value(1))
                    .andExpect(jsonPath("$.readingMinutes").value(1));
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
                    .andExpect(jsonPath("$.readingMinutes").value(0));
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
