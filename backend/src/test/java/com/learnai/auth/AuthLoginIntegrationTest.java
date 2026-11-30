package com.learnai.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
class AuthLoginIntegrationTest {

    private static final String PASSWORD = "secret123456";

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private LoginAttemptRepository loginAttemptRepository;

    @BeforeEach
    void setUp() throws Exception {
        userRepository.deleteAll();
        loginAttemptRepository.deleteAll();
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RegisterRequest("ada@example.com", PASSWORD))))
                .andExpect(status().isCreated());
    }

    private ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new LoginRequest(email, password))));
    }

    @Test
    void validCredentialsReturnJwtValidFor7DaysQuickly() throws Exception {
        long start = System.nanoTime();
        MvcResult result = login(" ADA@example.com ", PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.email").value("ada@example.com"))
                .andExpect(jsonPath("$.user.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.token").doesNotExist())
                .andExpect(jsonPath("$.expiresAt").exists())
                .andReturn();
        // Critère « tableau de bord en moins de 2 s » : la connexion (BCrypt compris) en consomme une fraction.
        assertThat(java.time.Duration.ofNanos(System.nanoTime() - start)).isLessThan(java.time.Duration.ofSeconds(2));

        // JWT uniquement dans un cookie HttpOnly (illisible par JavaScript), jamais envoyé cross-site.
        String setCookie = result.getResponse().getHeader("Set-Cookie");
        assertThat(setCookie).startsWith(SessionCookies.NAME + "=").contains("HttpOnly")
                .contains("SameSite=Strict").contains("Path=/").contains("Max-Age=604800");
        String token = Sessions.token(result);
        JsonNode claims = objectMapper.readTree(
                Base64.getUrlDecoder().decode(token.split("\\.")[1]));
        assertThat(claims.get("exp").asLong() - claims.get("iat").asLong()).isEqualTo(7 * 24 * 3600);
        assertThat(claims.get("sub").asText()).isEqualTo(userRepository.findByEmail("ada@example.com").orElseThrow().getId());

        mvc.perform(get("/api/auth/me").cookie(Sessions.cookie(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("ada@example.com"));
    }

    @ParameterizedTest
    @CsvSource({"ada@example.com,wrongpass1", "nobody@example.com,secret123456", "ada@example.com,SECRET1234"})
    void invalidCredentialsReturn401WithoutTellingWhichFieldIsWrong(String email, String password) throws Exception {
        String body = login(email, password)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid email or password."))
                .andExpect(jsonPath("$.errors").isEmpty())
                .andExpect(jsonPath("$.token").doesNotExist())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(body).doesNotContain("\"email\"").doesNotContain("\"password\"");
    }

    @Test
    void unknownEmailAndWrongPasswordGiveIdenticalResponses() throws Exception {
        String unknown = login("nobody@example.com", PASSWORD).andReturn().getResponse().getContentAsString();
        String wrong = login("ada@example.com", "wrongpass1").andReturn().getResponse().getContentAsString();
        assertThat(unknown).isEqualTo(wrong);
    }

    @Test
    void overlongPasswordIsRejectedAs401Not500() throws Exception {
        login("ada@example.com", "a1".repeat(50)).andExpect(status().isUnauthorized());
    }

    @Test
    void missingFieldsAreRejectedAs400() throws Exception {
        login("", "").andExpect(status().isBadRequest());
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void protectedApiRoutesReturn401WithoutValidToken() throws Exception {
        String foreign = new JwtService("z".repeat(32), java.time.Duration.ofHours(24), java.time.Clock.systemUTC())
                .generate("someone", "x@example.com");
        for (String path : new String[] {"/api/auth/me", "/api/courses", "/api/anything/else"}) {
            mvc.perform(get(path))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.message").value("Authentication required."));
            mvc.perform(get(path).cookie(Sessions.cookie("not-a-jwt")))
                    .andExpect(status().isUnauthorized());
            // Le jeton n'est accepté que dans le cookie HttpOnly, plus dans l'en-tête Authorization.
            mvc.perform(get(path).header("Authorization", "Bearer " + jwtService.generate("u1", "a@b.co")))
                    .andExpect(status().isUnauthorized());
            mvc.perform(get(path).cookie(Sessions.cookie(foreign)))
                    .andExpect(status().isUnauthorized());
            mvc.perform(get(path).header("Authorization", "Basic YWRhOnNlY3JldDEyMw=="))
                    .andExpect(status().isUnauthorized());
        }
    }
}
