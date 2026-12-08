package com.learnai.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.AdminAccounts;
import com.learnai.user.User;
import com.learnai.user.UserRepository;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Dette « compte de recette à préparer » (story #109) : compte ACTIF créé au démarrage d'après la configuration. */
@SpringBootTest(properties = {
        "app.acceptance-account.email= Acceptance@Example.com ",
        "app.acceptance-account.password=" + AcceptanceAccountIntegrationTest.PASSWORD
})
@AutoConfigureMockMvc
class AcceptanceAccountIntegrationTest {

    static final String PASSWORD = "acceptance-test-1";
    private static final String EMAIL = "acceptance@example.com";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private AcceptanceAccount acceptance;

    @Autowired
    private UserRepository users;

    @Autowired
    private LoginAttemptRepository loginAttempts;

    @Autowired
    private RecordingMailer mailer;

    @Autowired
    private PasswordEncoder encoder;

    @Autowired
    private SessionService sessions;

    @Autowired
    private LoginAttemptService loginAttemptService;

    @Autowired
    private AdminAccounts admins;

    @BeforeEach
    void clean() {
        users.deleteAll();
        loginAttempts.deleteAll();
        mailer.clear();
    }

    private AcceptanceAccount configured(String email, String password, AdminAccounts admins) {
        return new AcceptanceAccount(email, password, "", users, encoder, sessions, loginAttemptService, admins,
                Clock.systemUTC());
    }

    private ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(new LoginRequest(email, password))));
    }

    @Test
    void theConfiguredAccountIsCreatedActiveAndCanLogInWithoutAnyEmail() throws Exception {
        assertThat(acceptance.email()).isEqualTo(EMAIL);
        assertThat(acceptance.ensure()).isEqualTo(AcceptanceAccount.Outcome.CREATED);

        User user = users.findByEmail(EMAIL).orElseThrow();
        assertThat(user.isAcceptanceAccount()).isTrue();
        assertThat(user.isEmailVerified()).isTrue();
        assertThat(user.getPasswordHash()).isNotEqualTo(PASSWORD);
        assertThat(mailer.last(EMAIL)).isEmpty();

        String token = Sessions.token(login(EMAIL, PASSWORD).andExpect(status().isOk())
                .andExpect(jsonPath("$.user.email").value(EMAIL))
                .andExpect(jsonPath("$.user.admin").value(false)).andReturn());
        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(token))).andExpect(status().isOk());
    }

    @Test
    void everyRestartKeepsTheSameAccountAndItsSessionsWhenThePasswordIsUnchanged() throws Exception {
        acceptance.ensure();
        String id = users.findByEmail(EMAIL).orElseThrow().getId();
        String token = Sessions.token(login(EMAIL, PASSWORD).andExpect(status().isOk()).andReturn());

        assertThat(acceptance.ensure()).isEqualTo(AcceptanceAccount.Outcome.UNCHANGED);

        assertThat(users.findByEmail(EMAIL).orElseThrow().getId()).isEqualTo(id);
        assertThat(users.count()).isEqualTo(1);
        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(token))).andExpect(status().isOk());
    }

    @Test
    void aNewPasswordReplacesTheOldOneAndClosesItsSessions() throws Exception {
        acceptance.ensure();
        String token = Sessions.token(login(EMAIL, PASSWORD).andExpect(status().isOk()).andReturn());
        sessions.clearCache();

        String next = "another-acceptance-2";
        assertThat(configured(EMAIL, next, admins).ensure()).isEqualTo(AcceptanceAccount.Outcome.PASSWORD_UPDATED);

        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(token))).andExpect(status().isUnauthorized());
        login(EMAIL, PASSWORD).andExpect(status().isUnauthorized());
        login(EMAIL, next).andExpect(status().isOk());
    }

    @Test
    void aLockedAcceptanceAccountIsUnlockedAtTheNextStart() throws Exception {
        acceptance.ensure();
        for (int i = 0; i < 5; i++) {
            login(EMAIL, "wrong-password-" + i);
        }
        assertThat(login(EMAIL, PASSWORD).andReturn().getResponse().getStatus()).isNotEqualTo(200);

        assertThat(acceptance.ensure()).isEqualTo(AcceptanceAccount.Outcome.UNCHANGED);

        login(EMAIL, PASSWORD).andExpect(status().isOk());
    }

    @Test
    void anOrdinaryLearnerAccountWithThisEmailIsNeverTakenOver() throws Exception {
        String own = "learner-own-pass-3";
        Accounts.register(mvc, mailer, EMAIL, own);

        assertThat(acceptance.ensure()).isEqualTo(AcceptanceAccount.Outcome.REFUSED_EXISTING_ACCOUNT);

        assertThat(users.findByEmail(EMAIL).orElseThrow().isAcceptanceAccount()).isFalse();
        login(EMAIL, PASSWORD).andExpect(status().isUnauthorized());
        login(EMAIL, own).andExpect(status().isOk());
    }

    @Test
    void anUnconfirmedRegistrationWithThisEmailIsNeitherActivatedNorTakenOver() throws Exception {
        Accounts.registerUnverified(mvc, EMAIL, "learner-own-pass-4");

        assertThat(acceptance.ensure()).isEqualTo(AcceptanceAccount.Outcome.REFUSED_EXISTING_ACCOUNT);

        assertThat(users.findByEmail(EMAIL).orElseThrow().isEmailVerified()).isFalse();
    }

    @Test
    void nothingIsCreatedWhenNoAccountIsConfigured() {
        assertThat(configured("", "", admins).ensure()).isEqualTo(AcceptanceAccount.Outcome.DISABLED);
        assertThat(configured(null, null, admins).email()).isNull();
        assertThat(users.count()).isZero();
    }

    @Test
    void anInvalidConfigurationRefusesToStart() {
        assertThatThrownBy(() -> configured(EMAIL, "", admins))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("ACCEPTANCE_ACCOUNT_PASSWORD");
        assertThatThrownBy(() -> configured(EMAIL, "short1", admins))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("password rule");
        assertThatThrownBy(() -> configured("not-an-email", PASSWORD, admins))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("valid email");
    }

    @Test
    void anAdministratorCannotBeTheAcceptanceAccount() {
        AcceptanceAccount admin = configured(EMAIL, PASSWORD, new AdminAccounts(EMAIL));

        assertThatThrownBy(admin::ensure).isInstanceOf(IllegalStateException.class).hasMessageContaining("administrator");
        assertThat(users.count()).isZero();
    }

    @Test
    void thePasswordCanBeReadFromAFile(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("acceptance-password");
        Files.writeString(file, PASSWORD + "\n");

        assertThat(AcceptanceAccount.resolvePassword("", file.toString())).isEqualTo(PASSWORD);
        assertThat(AcceptanceAccount.resolvePassword("direct-pass-123", file.toString())).isEqualTo("direct-pass-123");
        assertThat(AcceptanceAccount.resolvePassword("", "")).isNull();
        assertThatThrownBy(() -> AcceptanceAccount.resolvePassword("", dir.resolve("missing").toString()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("ACCEPTANCE_ACCOUNT_PASSWORD_FILE");
    }

    /**
     * Story #111 : sur la pile de TEST ({@code ACCEPTANCE_ACCOUNT_EXPECTED=true}, docker-compose.devpilot.yml), un
     * compte de recette non déclaré est signalé au démarrage avec la marche à suivre ; jamais ailleurs.
     */
    @Test
    void aTestStackWithoutAcceptanceAccountSaysWhatToDeclare() {
        assertThat(AcceptanceAccount.missingWarning(true, AcceptanceAccount.Outcome.DISABLED))
                .contains("ACCEPTANCE_ACCOUNT_EMAIL").contains("ACCEPTANCE_ACCOUNT_PASSWORD").contains(".env")
                .contains("docs/06-recette-de-livraison.md");
        assertThat(AcceptanceAccount.missingWarning(false, AcceptanceAccount.Outcome.DISABLED)).isNull();
        assertThat(AcceptanceAccount.missingWarning(true, AcceptanceAccount.Outcome.CREATED)).isNull();
        assertThat(AcceptanceAccount.missingWarning(true, AcceptanceAccount.Outcome.UNCHANGED)).isNull();
    }
}
