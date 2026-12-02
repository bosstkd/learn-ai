package com.learnai.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
 * Jeton CSRF « double submit » : toute requête qui modifie l'état exige l'en-tête X-XSRF-TOKEN égal au cookie
 * XSRF-TOKEN. MockMvc construit ici SANS le jeton automatique des autres tests ({@code support/CsrfMockMvc}) et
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

    @Test
    void authenticatedChangesNeedTheTokenEvenWithAValidSessionCookie() throws Exception {
        Cookie csrf = csrfCookie();
        String session = Sessions.token(mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(LOGIN_BODY).cookie(csrf).header("X-XSRF-TOKEN", csrf.getValue())).andReturn());

        // Requête forgée par un autre site (cookie de session envoyé par un vieux navigateur, pas d'en-tête).
        mvc.perform(post("/api/auth/logout-all").cookie(Sessions.cookie(session)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(session))).andExpect(status().isOk());

        mvc.perform(post("/api/auth/logout-all").cookie(Sessions.cookie(session), csrf)
                        .header("X-XSRF-TOKEN", csrf.getValue()))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/roadmap").cookie(Sessions.cookie(session))).andExpect(status().isUnauthorized());
    }

    @Test
    void readsDoNotNeedATokenAndReceiveTheCookie() throws Exception {
        MvcResult result = mvc.perform(get("/api/health")).andExpect(status().isOk()).andReturn();
        assertThat(result.getResponse().getCookie("XSRF-TOKEN")).isNotNull();
    }
}
