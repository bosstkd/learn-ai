package com.learnai.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.learnai.auth.LoginAttemptRepository;
import com.learnai.mail.EmailContext;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.UserLocales;
import com.learnai.user.UserRepository;
import java.time.ZoneId;
import java.util.Locale;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Story #117 : chaque réponse d'erreur porte un {@code code} stable (le message anglais reste présent), les erreurs de
 * champ sont codées, les messages de succès aussi ; les emails partent dans la langue et le fuseau du profil.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ApiCodesIntegrationTest {

    private static final String PASSWORD = "correct-horse-123";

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
    private LoginAttemptRepository attempts;

    @Autowired
    private UserLocales locales;

    @BeforeEach
    void setUp() {
        users.deleteAll();
        attempts.deleteAll();
        mailer.clear();
    }

    @Test
    void errorResponsesCarryAStableCodeNextToTheEnglishMessage() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"nobody@example.com\",\"password\":\"whatever-123456\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_INVALID_CREDENTIALS"))
                .andExpect(jsonPath("$.message").value("Invalid email or password."));

        mvc.perform(get("/api/roadmap"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldCodes.email").value("FIELD_REQUIRED"))
                .andExpect(jsonPath("$.errors.email").isNotEmpty());

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @Test
    void notFoundAndParameterisedErrorsAreCoded() throws Exception {
        String token = Sessions.token(Accounts.register(mvc, mailer, "codes@example.com", PASSWORD));
        mvc.perform(get("/api/courses/no-such-course").cookie(Sessions.cookie(token)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("COURSE_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Course not found."))
                .andExpect(jsonPath("$.params").doesNotExist())
                .andExpect(jsonPath("$.fieldCodes").doesNotExist());

        mvc.perform(post("/api/reviews/x:y").cookie(Sessions.cookie(token)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":\"MAYBE\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("FLASHCARD_INVALID_RATING"))
                .andExpect(jsonPath("$.fieldCodes.rating").value("FLASHCARD_RATING_CHOICES"));
    }

    @Test
    void successMessagesAreCodedToo() throws Exception {
        mvc.perform(post("/api/auth/forgot-password").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"unknown@example.com\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.code").value("AUTH_PASSWORD_RESET_REQUESTED"))
                .andExpect(jsonPath("$.message").value(SuccessCode.AUTH_PASSWORD_RESET_REQUESTED.message()));
        mvc.perform(post("/api/auth/resend-verification").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"unknown@example.com\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.code").value("AUTH_VERIFICATION_RESENT"));
    }

    @Test
    void theSignUpEmailUsesTheLanguageAndTimeZoneDeclaredAtSignUp() throws Exception {
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .header("X-Time-Zone", "Europe/Paris")
                        .content("{\"email\":\"fr@example.com\",\"password\":\"" + PASSWORD + "\",\"locale\":\"fr\"}"))
                .andExpect(status().isCreated());

        EmailContext context = mailer.lastContext("fr@example.com").orElseThrow();
        assertThat(context.locale()).isEqualTo(Locale.FRENCH);
        assertThat(context.zone()).isEqualTo(ZoneId.of("Europe/Paris"));
        assertThat(context.expiresAt()).isNotNull();
        assertThat(users.findByEmail("fr@example.com").orElseThrow().getLocale()).isEqualTo("fr");
    }

    @Test
    void withoutLanguageTheEmailIsInEnglishAndLaterEmailsFollowTheProfile() throws Exception {
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .header("X-Time-Zone", "not a zone")
                        .content("{\"email\":\"en@example.com\",\"password\":\"" + PASSWORD + "\"}"))
                .andExpect(status().isCreated());
        EmailContext first = mailer.lastContext("en@example.com").orElseThrow();
        assertThat(first.locale()).isEqualTo(Locale.ENGLISH);

        Accounts.verify(mvc, mailer, "en@example.com");
        locales.update(users.findByEmail("en@example.com").orElseThrow().getId(), "fr");
        mvc.perform(post("/api/auth/forgot-password").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"en@example.com\"}"))
                .andExpect(status().isAccepted());
        assertThat(mailer.passwordResets("en@example.com")).hasSize(1);
        assertThat(mailer.lastContext("en@example.com").orElseThrow().locale()).isEqualTo(Locale.FRENCH);
    }
}
