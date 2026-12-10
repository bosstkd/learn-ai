package com.learnai.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.config.JsonAccessDeniedHandler;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.Sessions;
import com.learnai.user.User;
import com.learnai.user.UserRepository;
import java.time.Instant;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * Jeton CSRF « double submit » signé et lié à la session : toute requête qui modifie l'état exige l'en-tête
 * X-XSRF-TOKEN égal au cookie XSRF-TOKEN, et ce jeton doit être signé pour la session courante (ou anonyme). MockMvc construit ici SANS le jeton automatique des autres tests ({@code support/CsrfMockMvc}) et
 * contexte Spring dédié : le {@code csrf()} de spring-security-test remplace durablement le dépôt de jetons du
 * filtre CSRF partagé, il ne doit jamais être utilisé dans ce contexte (compte créé directement en base).
 */
@SpringBootTest(properties = "learnai.test.context=csrf")
class CsrfProtectionIntegrationTest {

    private static final String LOGIN_BODY = "{\"email\":\"ada@example.com\",\"password\":\"secret123456\"}";

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private PasswordEncoder encoder;

    @Autowired
    private UserRepository users;

    @Autowired
    private LoginAttemptRepository attempts;

    @Autowired
    private ObjectMapper objectMapper;

    private MockMvc mvc;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        attempts.deleteAll();
        users.save(new User("ada@example.com", encoder.encode("secret123456"), Instant.now()));
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private Cookie csrfCookie() throws Exception {
        MvcResult result = mvc.perform(get("/api/auth/csrf")).andExpect(status().isOk())
                .andExpect(jsonPath("$.headerName").value("X-XSRF-TOKEN"))
                .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        Cookie cookie = result.getResponse().getCookie("XSRF-TOKEN");
        assertThat(cookie).isNotNull();
        assertThat(cookie.getValue()).isEqualTo(body.path("token").asText()).isNotBlank();
        return cookie;
    }

    @Autowired
    private com.learnai.reminder.UnsubscribeTokens unsubscribeTokens;

    /**
     * Story #146 : désinscription en un clic (RFC 8058) : la messagerie poste le formulaire
     * {@code List-Unsubscribe=One-Click} SANS cookie ni en-tête CSRF ; seule cette adresse en est dispensée.
     */
    @Test
    void theOneClickUnsubscribePostNeedsNoCsrfTokenButASignedLink() throws Exception {
        User ada = users.findByEmail("ada@example.com").orElseThrow();
        org.springframework.data.mongodb.core.MongoTemplate mongo =
                context.getBean(org.springframework.data.mongodb.core.MongoTemplate.class);
        mongo.updateFirst(org.springframework.data.mongodb.core.query.Query.query(
                        org.springframework.data.mongodb.core.query.Criteria.where("_id").is(ada.getId())),
                new org.springframework.data.mongodb.core.query.Update().set("reviewReminders", true), User.class);

        mvc.perform(post("/api/reminders/unsubscribe").param("token", unsubscribeTokens.issue(ada.getId()))
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED).content("List-Unsubscribe=One-Click"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("REVIEW_REMINDERS_UNSUBSCRIBED"));
        assertThat(users.findById(ada.getId()).orElseThrow().getReviewReminders()).isFalse();

        mvc.perform(post("/api/reminders/unsubscribe").param("token", ada.getId() + ".forged")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED).content("List-Unsubscribe=One-Click"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REVIEW_REMINDER_UNSUBSCRIBE_INVALID"))
                .andExpect(jsonPath("$.errors.token").exists());
        // Les autres écritures restent protégées.
        mvc.perform(put("/api/me/review-reminders").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":true,\"hour\":8}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void tokenEndpointIsPublicAndSetsAReadableStrictCookie() throws Exception {
        MvcResult result = mvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn();
        Cookie cookie = result.getResponse().getCookie("XSRF-TOKEN");
        assertThat(cookie).isNotNull();
        assertThat(cookie.getAttribute("SameSite")).isEqualTo("Strict");
        assertThat(cookie.getPath()).isEqualTo("/");
        assertThat(cookie.isHttpOnly()).isFalse(); // lu par le JavaScript de l'application
    }

    @Test
    void loginWithoutTokenIsRefusedWithAJson403() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY))
                .andExpect(status().isForbidden())
                .andExpect(header().string(JsonAccessDeniedHandler.CSRF_REJECTED_HEADER, "true"))
                .andExpect(jsonPath("$.message").value(JsonAccessDeniedHandler.CSRF_MESSAGE))
                .andExpect(jsonPath("$.errors").isEmpty())
                .andExpect(result -> assertThat(Sessions.token(result)).isNull());
    }

    @Test
    void headerMustMatchTheCookie() throws Exception {
        Cookie cookie = csrfCookie();
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY)
                        .cookie(cookie).header("X-XSRF-TOKEN", "forged-value"))
                .andExpect(status().isForbidden());
        // En-tête sans cookie (autre site qui devinerait une valeur) : refusé aussi.
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY)
                        .header("X-XSRF-TOKEN", cookie.getValue()))
                .andExpect(status().isForbidden());

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY)
                        .cookie(cookie).header("X-XSRF-TOKEN", cookie.getValue()))
                .andExpect(status().isOk());
    }

    /** Connexion avec le jeton anonyme : renvoie {session, jeton CSRF lié à cette session (cookie de la réponse)}. */
    private Cookie[] login(String body) throws Exception {
        Cookie csrf = csrfCookie();
        MvcResult result = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(body).cookie(csrf).header("X-XSRF-TOKEN", csrf.getValue()))
                .andExpect(status().isOk()).andReturn();
        Cookie rotated = result.getResponse().getCookie("XSRF-TOKEN");
        assertThat(rotated).isNotNull();
        assertThat(rotated.getValue()).isNotEqualTo(csrf.getValue());
        return new Cookie[] {Sessions.cookie(Sessions.token(result)), rotated};
    }

    @Test
    void authenticatedChangesNeedTheTokenEvenWithAValidSessionCookie() throws Exception {
        Cookie[] login = login(LOGIN_BODY);
        Cookie session = login[0];
        Cookie csrf = login[1];

        // Requête forgée par un autre site (cookie de session envoyé par un vieux navigateur, pas d'en-tête).
        mvc.perform(post("/api/auth/logout-all").cookie(session))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/roadmap").cookie(session)).andExpect(status().isOk());

        mvc.perform(post("/api/auth/logout-all").cookie(session, csrf)
                        .header("X-XSRF-TOKEN", csrf.getValue()))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/roadmap").cookie(session)).andExpect(status().isUnauthorized());
    }

    @Test
    void aCookieWrittenByAnotherOriginIsWorthlessEvenWhenTheHeaderMatchesIt() throws Exception {
        // « Cookie tossing » : un sous-domaine compromis pose XSRF-TOKEN=valeur choisie et l'envoie en en-tête.
        Cookie tossed = new Cookie("XSRF-TOKEN", "attacker-chosen-value");
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY)
                        .cookie(tossed).header("X-XSRF-TOKEN", tossed.getValue()))
                .andExpect(status().isForbidden())
                .andExpect(header().string(JsonAccessDeniedHandler.CSRF_REJECTED_HEADER, "true"));

        Cookie[] login = login(LOGIN_BODY);
        Cookie session = login[0];
        // Même avec un format plausible, ou un jeton anonyme valide obtenu par l'attaquant : refusé pour la session.
        Cookie anonymous = csrfCookie();
        Cookie fakeSigned = new Cookie("XSRF-TOKEN", "bm9uY2U.c2lnbmF0dXJl");
        for (Cookie csrf : new Cookie[] {anonymous, fakeSigned}) {
            mvc.perform(post("/api/auth/logout-all").cookie(session, csrf).header("X-XSRF-TOKEN", csrf.getValue()))
                    .andExpect(status().isForbidden())
                    .andExpect(header().string(JsonAccessDeniedHandler.CSRF_REJECTED_HEADER, "true"));
        }
        mvc.perform(get("/api/roadmap").cookie(session)).andExpect(status().isOk());
    }

    @Test
    void aTokenIsBoundToItsOwnSession() throws Exception {
        users.save(new User("bob@example.com", encoder.encode("secret123456"), Instant.now()));
        Cookie[] ada = login(LOGIN_BODY);
        Cookie[] bob = login("{\"email\":\"bob@example.com\",\"password\":\"secret123456\"}");

        // Jeton de la session de Bob (connu d'un attaquant) présenté avec la session d'Ada : refusé.
        mvc.perform(post("/api/auth/logout-all").cookie(ada[0], bob[1]).header("X-XSRF-TOKEN", bob[1].getValue()))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/logout-all").cookie(ada[0], ada[1]).header("X-XSRF-TOKEN", ada[1].getValue()))
                .andExpect(status().isNoContent());
    }

    @Test
    void aRejectedTokenIsReplacedByOneBoundToTheCurrentSession() throws Exception {
        Cookie session = login(LOGIN_BODY)[0];
        Cookie stale = csrfCookie(); // jeton anonyme, d'avant la connexion
        MvcResult rejected = mvc.perform(post("/api/auth/logout-all").cookie(session, stale)
                        .header("X-XSRF-TOKEN", stale.getValue()))
                .andExpect(status().isForbidden()).andReturn();
        Cookie fresh = rejected.getResponse().getCookie("XSRF-TOKEN");
        assertThat(fresh).isNotNull();
        // Comme le front : nouvelle tentative avec le jeton reçu.
        mvc.perform(post("/api/auth/logout-all").cookie(session, fresh).header("X-XSRF-TOKEN", fresh.getValue()))
                .andExpect(status().isNoContent());
    }

    @Test
    void theTokenEndpointReturnsATokenBoundToTheCurrentSession() throws Exception {
        Cookie session = login(LOGIN_BODY)[0];
        MvcResult result = mvc.perform(get("/api/auth/csrf").cookie(session)).andExpect(status().isOk()).andReturn();
        String token = objectMapper.readTree(result.getResponse().getContentAsString()).path("token").asText();
        mvc.perform(post("/api/auth/logout-all").cookie(session, new Cookie("XSRF-TOKEN", token))
                        .header("X-XSRF-TOKEN", token))
                .andExpect(status().isNoContent());
    }

    /**
     * Story #122 : le jeton reçu à la déconnexion est valable pour la connexion suivante (avant : cookie resté lié
     * à la session fermée => connexion refusée une fois (403 X-CSRF-Rejected) puis rejouée par le front).
     */
    @Test
    void theTokenReceivedAtLogoutIsAcceptedByTheNextLogin() throws Exception {
        for (String logoutPath : new String[] {"/api/auth/logout", "/api/auth/logout-all"}) {
            Cookie[] login = login(LOGIN_BODY);
            MvcResult logout = mvc.perform(post(logoutPath).cookie(login).header("X-XSRF-TOKEN", login[1].getValue()))
                    .andExpect(status().isNoContent()).andReturn();
            Cookie anonymous = logout.getResponse().getCookie("XSRF-TOKEN");
            assertThat(anonymous).as(logoutPath).isNotNull();
            assertThat(anonymous.getValue()).isNotBlank().isNotEqualTo(login[1].getValue());
            assertThat(anonymous.getAttribute("SameSite")).isEqualTo("Strict");
            // Le navigateur n'a plus de session (cookie effacé) : seul le jeton reçu est présenté.
            mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(LOGIN_BODY)
                            .cookie(anonymous).header("X-XSRF-TOKEN", anonymous.getValue()))
                    .andExpect(status().isOk());
        }
    }

    /**
     * Story #122 : la 1re écriture qui suit la connexion passe avec le jeton de la réponse de connexion, même si des
     * lectures authentifiées sont parties en parallèle. Avant, chaque requête authentifiée (CsrfAuthenticationStrategy
     * de Spring) effaçait puis réécrivait le cookie : l'écriture partait avec l'en-tête lu avant ce remplacement et
     * le nouveau cookie => 403 X-CSRF-Rejected puis nouvelle tentative.
     */
    @Test
    void theFirstWriteAfterLoginIsAcceptedEvenAfterParallelAuthenticatedReads() throws Exception {
        Cookie[] login = login(LOGIN_BODY);
        Cookie jar = login[1];
        for (String path : new String[] {"/api/auth/me", "/api/roadmap", "/api/dashboard"}) {
            MvcResult read = mvc.perform(get(path).cookie(login[0], jar)).andExpect(status().isOk()).andReturn();
            assertThat(read.getResponse().getHeaders("Set-Cookie")).as(path)
                    .noneMatch(cookie -> cookie.startsWith("XSRF-TOKEN="));
            Cookie replaced = read.getResponse().getCookie("XSRF-TOKEN");
            if (replaced != null) {
                jar = replaced; // comme le navigateur : le dernier cookie reçu est envoyé
            }
        }
        // en-tête lu par le JavaScript juste après la connexion, cookie actuel du navigateur
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/api/me/locale")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"locale\":\"fr\"}")
                        .cookie(login[0], jar).header("X-XSRF-TOKEN", login[1].getValue()))
                .andExpect(status().isOk());
    }

    @Test
    void readsDoNotNeedATokenAndReceiveTheCookie() throws Exception {
        MvcResult result = mvc.perform(get("/api/health")).andExpect(status().isOk()).andReturn();
        assertThat(result.getResponse().getCookie("XSRF-TOKEN")).isNotNull();
    }
}
