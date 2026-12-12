package com.learnai.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.User;
import com.learnai.user.UserLocales;
import com.learnai.user.UserRepository;
import com.learnai.user.UserThemes;
import jakarta.servlet.http.Cookie;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Story #149 : thème de l'interface enregistré sur le compte ({@code User.theme}) par {@code PATCH /api/me/theme}
 * ($set / $unset ciblé, comme la langue), renvoyé par {@code GET /api/me} et à la connexion ({@code null} = système).
 */
@SpringBootTest
@AutoConfigureMockMvc
class UserThemeIntegrationTest {

    private static final String PASSWORD = "secret123456";
    private static final String EMAIL = "night-owl@example.com";

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private RecordingMailer mailer;

    @Autowired
    private UserRepository users;

    @Autowired
    private LoginAttemptRepository loginAttempts;

    @Autowired
    private MongoTemplate mongo;

    @Autowired
    private UserThemes themes;

    @Autowired
    private UserLocales locales;

    private Cookie session;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        loginAttempts.deleteAll();
        session = Sessions.cookie(Sessions.token(Accounts.register(mvc, mailer, EMAIL, PASSWORD)));
    }

    private ResultActions saveTheme(Cookie cookie, String body) throws Exception {
        return mvc.perform(patch("/api/me/theme").cookie(cookie).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private Document raw() {
        return mongo.getCollection("users").find(new Document("email", EMAIL)).first();
    }

    @Test
    void aNewAccountFollowsTheSystemTheme() throws Exception {
        mvc.perform(get("/api/me").cookie(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.theme").isEmpty());
        assertThat(raw().containsKey("theme")).isFalse();
    }

    @Test
    void theChosenThemeIsStoredReturnedAndFoundAgainAtLogin() throws Exception {
        saveTheme(session, "{\"theme\":\"dark\"}").andExpect(status().isOk()).andExpect(jsonPath("$.theme").value("dark"));

        assertThat(users.findByEmail(EMAIL)).map(User::getTheme).contains("dark");
        mvc.perform(get("/api/me").cookie(session)).andExpect(jsonPath("$.theme").value("dark"));
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + EMAIL + "\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.theme").value("dark"));

        saveTheme(session, "{\"theme\":\"light\"}").andExpect(status().isOk());
        mvc.perform(get("/api/me").cookie(session)).andExpect(jsonPath("$.theme").value("light"));
    }

    @Test
    void nullGoesBackToTheSystemThemeByRemovingTheField() throws Exception {
        saveTheme(session, "{\"theme\":\"dark\"}").andExpect(status().isOk());
        saveTheme(session, "{\"theme\":null}").andExpect(status().isOk()).andExpect(jsonPath("$.theme").isEmpty());
        assertThat(raw().containsKey("theme")).isFalse();
        mvc.perform(get("/api/me").cookie(session)).andExpect(jsonPath("$.theme").isEmpty());
        // corps vide = système aussi
        saveTheme(session, "{\"theme\":\"light\"}").andExpect(status().isOk());
        saveTheme(session, "{}").andExpect(status().isOk());
        assertThat(raw().containsKey("theme")).isFalse();
    }

    @Test
    void anUnsupportedThemeIsRejectedWithACodedFieldError() throws Exception {
        for (String body : new String[] {"{\"theme\":\"sepia\"}", "{\"theme\":\"DARK\"}", "{\"theme\":\"\"}", "{\"theme\":\"system\"}"}) {
            saveTheme(session, body).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors.theme").value(ThemeRequest.MESSAGE))
                    .andExpect(jsonPath("$.fieldCodes.theme").value("FIELD_INVALID"));
        }
        assertThat(users.findByEmail(EMAIL)).map(User::getTheme).isEmpty();
    }

    @Test
    void theThemeRouteRequiresASession() throws Exception {
        mvc.perform(patch("/api/me/theme").contentType(MediaType.APPLICATION_JSON).content("{\"theme\":\"dark\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void savingTheThemeIsATargetedUpdateThatKeepsTheRestOfTheAccount() throws Exception {
        User before = users.findByEmail(EMAIL).orElseThrow();
        locales.update(before.getId(), "fr");
        saveTheme(session, "{\"theme\":\"dark\"}").andExpect(status().isOk());
        User after = users.findByEmail(EMAIL).orElseThrow();
        assertThat(after.getPasswordHash()).isEqualTo(before.getPasswordHash());
        assertThat(after.getCreatedAt()).isEqualTo(before.getCreatedAt());
        assertThat(after.getLocale()).isEqualTo("fr");
        assertThat(after.getTheme()).isEqualTo("dark");
    }

    @Test
    void theStoreRefusesAnUnknownThemeAndReportsAMissingAccount() {
        String id = users.findByEmail(EMAIL).orElseThrow().getId();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> themes.update(id, "sepia"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(themes.update("missing-account", "dark")).isFalse();
        assertThat(themes.update(id, null)).isTrue();
    }
}
