package com.learnai.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.Sessions;
import com.learnai.user.User;
import com.learnai.user.UserRepository;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Dette « Anciens mots de passe courts » : un compte créé avec 10 ou 11 caractères ne peut plus ouvrir de session
 * (403) tant qu'il n'a pas changé son mot de passe via {@code POST /api/auth/change-password}.
 */
@SpringBootTest
@AutoConfigureMockMvc
class LegacyPasswordIntegrationTest {

    private static final String EMAIL = "old@example.com";
    private static final String SHORT = "abcdef1234"; // 10 caractères, ancienne règle
    private static final String NEW = "a-much-longer-passw0rd";

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private UserRepository users;

    @Autowired
    private PasswordEncoder encoder;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private LoginAttemptRepository attempts;

    @Autowired
    private UncheckedPasswordSessionsMigration migration;

    @Autowired
    private SessionService sessionService;

    @Autowired
    private RevokedSessionRepository revoked;

    @Autowired
    private com.learnai.support.RecordingMailer mailer;

    private User user;

    @BeforeEach
    void setUp() {
        users.deleteAll();
        attempts.deleteAll();
        revoked.deleteAll();
        sessionService.clearCache();
        // Compte antérieur à la règle des 12 caractères (emailVerified absent = vérifié).
        user = users.save(new User(EMAIL, encoder.encode(SHORT), Instant.now()));
    }

    private ResultActions login(String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", EMAIL, "password", password))));
    }

    private ResultActions change(String current, String next) throws Exception {
        return mvc.perform(post("/api/auth/change-password").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", EMAIL, "currentPassword", current,
                        "newPassword", next))));
    }

    @Test
    void policyRecognisesLegacyPasswords() {
        assertThat(PasswordPolicy.isCompliant(SHORT)).isFalse();
        assertThat(PasswordPolicy.isCompliant("abcdefghijk1")).isTrue();
        assertThat(PasswordPolicy.isCompliant("abcdefghijkl")).isFalse(); // sans chiffre
        assertThat(PasswordPolicy.isCompliant(null)).isFalse();
    }

    @Test
    void aShortPasswordNoLongerOpensASession() throws Exception {
        login(SHORT).andExpect(status().isForbidden())
                .andExpect(cookie().doesNotExist(SessionCookies.NAME))
                .andExpect(jsonPath("$.errors.password").value("Password change required."))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("new one")));
        // un mauvais mot de passe reste un 401 générique
        login("wrong-password-1").andExpect(status().isUnauthorized());
    }

    @Test
    void changingThePasswordOpensASessionAndClosesTheOldOnes() throws Exception {
        String oldToken = jwtService.issue(user.getId(), EMAIL, "old-session").token();
        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(oldToken))).andExpect(status().isOk());

        MvcResult changed = change(SHORT, NEW).andExpect(status().isOk())
                .andExpect(jsonPath("$.user.email").value(EMAIL))
                .andExpect(jsonPath("$.expiresAt").isNotEmpty())
                .andReturn();
        String newToken = Sessions.token(changed);

        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(newToken))).andExpect(status().isOk());
        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(oldToken))).andExpect(status().isUnauthorized());
        login(SHORT).andExpect(status().isUnauthorized());
        login(NEW).andExpect(status().isOk());
        assertThat(users.findByEmail(EMAIL).orElseThrow().getPasswordChangedAt()).isNotNull();
    }

    @Test
    void theNewPasswordMustFollowThePolicyAndDiffer() throws Exception {
        change(SHORT, "short1").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.newPassword").isNotEmpty());
        change(SHORT, "abcdefghijklmnop").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.newPassword").isNotEmpty());
        String compliant = "abcdefghijk1";
        user.changePassword(encoder.encode(compliant), Instant.now());
        users.save(user);
        change(compliant, compliant).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.newPassword")
                        .value("The new password must be different from the current one."));
        login(compliant).andExpect(status().isOk());
    }

    @Test
    void wrongCurrentPasswordIsA401CountedAsAFailure() throws Exception {
        change("wrong-password-1", NEW).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid email or password."));
        assertThat(attempts.findById(LoginAttemptService.accountKey(EMAIL, "127.0.0.1"))).isPresent();
        mvc.perform(post("/api/auth/change-password").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", "nobody@example.com",
                                "currentPassword", SHORT, "newPassword", NEW))))
                .andExpect(status().isUnauthorized());
        login(SHORT).andExpect(status().isForbidden()); // rien n'a changé
    }

    // --- Sessions ouvertes avant la règle : fermées par la migration 004 ---

    @Test
    void sessionsOfAccountsWhosePasswordWasNeverCheckedAreClosedByTheMigration() throws Exception {
        String legacyToken = jwtService.issue(user.getId(), EMAIL, "legacy-session").token();
        User checked = new User("checked@example.com", encoder.encode(NEW), Instant.now());
        checked.markPasswordPolicyChecked(PasswordPolicy.VERSION);
        checked = users.save(checked);
        String checkedToken = jwtService.issue(checked.getId(), checked.getEmail(), "checked-session").token();
        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(legacyToken))).andExpect(status().isOk());

        assertThat(migration.migrate()).isEqualTo(1);

        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(legacyToken))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(checkedToken))).andExpect(status().isOk());
        // Le titulaire doit se reconnecter : mot de passe court => changement imposé.
        login(SHORT).andExpect(status().isForbidden());
    }

    @Test
    void accountsProvenCompliantByTheirDataKeepTheirSessions() throws Exception {
        // Inscrit avec vérification d'email (champ emailVerified écrit), conformité jamais notée.
        User verified = new User("verified@example.com", encoder.encode(NEW), Instant.now());
        verified.requireVerification("hash", Instant.now(), Instant.now().plusSeconds(60));
        verified.markEmailVerified(Instant.now());
        verified = users.save(verified);
        // Inscription jamais confirmée : la règle a tout de même été appliquée.
        User pending = new User("pending@example.com", encoder.encode(NEW), Instant.now());
        pending.requireVerification("hash2", Instant.now(), Instant.now().plusSeconds(60));
        pending = users.save(pending);
        // Mot de passe changé (changement ou réinitialisation : règle imposée).
        User changed = new User("changed@example.com", encoder.encode(NEW), Instant.now());
        changed.changePassword(encoder.encode(NEW), Instant.now());
        changed = users.save(changed);
        String legacyToken = jwtService.issue(user.getId(), EMAIL, "legacy-session").token();
        String verifiedToken = jwtService.issue(verified.getId(), verified.getEmail(), "verified-session").token();
        String changedToken = jwtService.issue(changed.getId(), changed.getEmail(), "changed-session").token();

        assertThat(migration.migrate()).isEqualTo(1); // seul le compte sans aucune preuve

        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(legacyToken))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(verifiedToken))).andExpect(status().isOk());
        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(changedToken))).andExpect(status().isOk());
        for (String email : new String[] {"verified@example.com", "pending@example.com", "changed@example.com"}) {
            assertThat(users.findByEmail(email).orElseThrow().getPasswordPolicyVersion())
                    .isEqualTo(UncheckedPasswordSessionsMigration.EVIDENCE_POLICY_VERSION);
        }
        assertThat(users.findByEmail(EMAIL).orElseThrow().getPasswordPolicyVersion()).isZero();
        assertThat(revoked.findById(RevokedSession.forUser(verified.getId()))).isEmpty();
        assertThat(revoked.findById(RevokedSession.forUser(pending.getId()))).isEmpty();
        // Rejouée : plus rien à marquer, le compte ancien est toujours le seul concerné.
        assertThat(migration.migrate()).isEqualTo(1);
    }

    @Test
    void aCompliantLoginMarksTheAccountSoTheMigrationLeavesItsSessionsOpen() throws Exception {
        String compliant = "abcdefghijk1";
        // Compte ancien dont le mot de passe était déjà assez long (aucune preuve dans ses données).
        users.deleteAll();
        user = users.save(new User(EMAIL, encoder.encode(compliant), Instant.now()));
        assertThat(users.findByEmail(EMAIL).orElseThrow().getPasswordPolicyVersion()).isZero();

        String token = Sessions.token(login(compliant).andExpect(status().isOk()).andReturn());
        assertThat(users.findByEmail(EMAIL).orElseThrow().getPasswordPolicyVersion())
                .isEqualTo(PasswordPolicy.VERSION);
        assertThat(migration.migrate()).isZero();
        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(token))).andExpect(status().isOk());
    }

    @Test
    void registrationAndPasswordChangeRecordTheCheckedPolicy() throws Exception {
        change(SHORT, NEW).andExpect(status().isOk());
        assertThat(users.findByEmail(EMAIL).orElseThrow().getPasswordPolicyVersion())
                .isEqualTo(PasswordPolicy.VERSION);
        com.learnai.support.Accounts.register(mvc, mailer, "fresh@example.com", NEW);
        assertThat(users.findByEmail("fresh@example.com").orElseThrow().getPasswordPolicyVersion())
                .isEqualTo(PasswordPolicy.VERSION);
    }
}
