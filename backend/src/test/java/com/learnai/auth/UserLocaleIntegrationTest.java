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
import com.learnai.user.UserRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Story #116 : langue de l'interface enregistrée sur le compte ({@code User.locale}) par {@code PATCH /api/me/locale},
 * renvoyée par {@code GET /api/me} et à la connexion (retrouvée sur un autre navigateur).
 */
@SpringBootTest
@AutoConfigureMockMvc
class UserLocaleIntegrationTest {

    private static final String PASSWORD = "secret123456";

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

    private Cookie session;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        loginAttempts.deleteAll();
        session = Sessions.cookie(Sessions.token(Accounts.register(mvc, mailer, "polyglot@example.com", PASSWORD)));
    }

    private ResultActions saveLocale(Cookie cookie, String body) throws Exception {
        return mvc.perform(patch("/api/me/locale").cookie(cookie).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void aNewAccountHasNoLocaleUntilOneIsChosen() throws Exception {
        mvc.perform(get("/api/me").cookie(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("polyglot@example.com"))
                .andExpect(jsonPath("$.locale").isEmpty())
                .andExpect(jsonPath("$.admin").value(false));
    }

    @Test
    void theChosenLocaleIsStoredAndFoundAgainAtLoginOnAnotherBrowser() throws Exception {
        saveLocale(session, "{\"locale\":\"fr\"}").andExpect(status().isOk()).andExpect(jsonPath("$.locale").value("fr"));

        assertThat(users.findByEmail("polyglot@example.com")).map(User::getLocale).contains("fr");
        mvc.perform(get("/api/me").cookie(session)).andExpect(jsonPath("$.locale").value("fr"));
        mvc.perform(get("/api/auth/me").cookie(session)).andExpect(jsonPath("$.locale").value("fr"));
        // autre navigateur : nouvelle connexion, la langue du profil est dans la réponse
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"polyglot@example.com\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.locale").value("fr"));

        saveLocale(session, "{\"locale\":\"en\"}").andExpect(status().isOk());
        mvc.perform(get("/api/me").cookie(session)).andExpect(jsonPath("$.locale").value("en"));
    }

    @Test
    void anUnsupportedOrMissingLocaleIsRejected() throws Exception {
        for (String body : new String[] {"{\"locale\":\"de\"}", "{\"locale\":\"FR\"}", "{\"locale\":\"\"}", "{}"}) {
            saveLocale(session, body).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Invalid request data."))
                    .andExpect(jsonPath("$.errors.locale").value(LocaleRequest.MESSAGE));
        }
        assertThat(users.findByEmail("polyglot@example.com")).map(User::getLocale).isEmpty();
    }

    @Test
    void theLocaleRoutesRequireASession() throws Exception {
        mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
        mvc.perform(patch("/api/me/locale").contentType(MediaType.APPLICATION_JSON).content("{\"locale\":\"fr\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void savingTheLocaleKeepsTheRestOfTheAccount() throws Exception {
        User before = users.findByEmail("polyglot@example.com").orElseThrow();
        saveLocale(session, "{\"locale\":\"fr\"}").andExpect(status().isOk());
        User after = users.findByEmail("polyglot@example.com").orElseThrow();
        assertThat(after.getPasswordHash()).isEqualTo(before.getPasswordHash());
        assertThat(after.isEmailVerified()).isTrue();
        assertThat(after.getCreatedAt()).isEqualTo(before.getCreatedAt());
    }

    @Test
    void theAccountTimeZoneIsReturnedOnceDeclaredSoTheInterfaceShowsDatesInIt() throws Exception {
        mvc.perform(get("/api/me").cookie(session)).andExpect(jsonPath("$.timeZone").isEmpty());
        // story #118 : premier fuseau déclaré (tableau de bord, en-tête X-Time-Zone) => fuseau du profil
        mvc.perform(get("/api/dashboard").cookie(session).header("X-Time-Zone", "Europe/Paris"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/me").cookie(session)).andExpect(jsonPath("$.timeZone").value("Europe/Paris"));
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"polyglot@example.com\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.timeZone").value("Europe/Paris"));
    }

    @Test
    void anInvalidStoredTimeZoneIsNeverSentToTheInterface() {
        assertThat(AuthService.validZone("Europe/Paris")).isEqualTo("Europe/Paris");
        assertThat(AuthService.validZone("Mars/Olympus")).isNull();
        assertThat(AuthService.validZone(" ")).isNull();
        assertThat(AuthService.validZone(null)).isNull();
    }
}
