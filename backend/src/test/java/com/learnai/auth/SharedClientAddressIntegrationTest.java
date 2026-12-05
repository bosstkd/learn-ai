package com.learnai.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.user.UserRepository;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Dettes « adresse partagée derrière un proxy sans X-Forwarded-For » et « en-tête X-LearnAI-Shared-Address cru sur
 * configuration » : l'en-tête n'est cru que s'il porte le secret partagé avec Nginx ; derrière l'adresse partagée,
 * chaque navigateur (cookie visiteur) a sa propre limite d'inscription et son propre blocage email + adresse, sous
 * un plafond commun ; pas de blocage de l'adresse entière à la connexion. Story #97 : un cookie neuf n'a sa propre
 * limite qu'une fois mûr ({@code VISITOR_COOKIE_MATURITY}) ; avant, il partage la limite des requêtes sans cookie
 * (un client qui jette ses cookies n'obtient pas de limite neuve). Story #105 : ces nouveaux visiteurs partagent
 * leur propre compteur ({@code |v|new}, {@code REGISTER_NEW_VISITORS_MAX_ATTEMPTS}), distinct de celui des requêtes
 * sans cookie ({@code |v|none}) : des scripts sans cookie n'épuisent pas la limite des vrais nouveaux visiteurs.
 */
@SpringBootTest(properties = {"app.registration.max-attempts=3", "app.registration.shared-max-attempts=6",
        "app.registration.new-visitors-max-attempts=4",
        "app.login.ip-max-failures=3", "app.client.trust-shared-address-header=true",
        "app.client.shared-address-secret=" + SharedClientAddressIntegrationTest.SECRET})
@AutoConfigureMockMvc
class SharedClientAddressIntegrationTest {

    static final String SECRET = "test-shared-address-secret-0123456789abcdef";
    private static final String PROXY = "10.1.2.3";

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
    private RecordingMailer mailer;

    @Autowired
    private LoginAttemptRepository attempts;

    @Autowired
    private MongoTemplate mongo;

    @Autowired
    private VisitorCookies visitors;

    @BeforeEach
    void cleanUp() {
        users.deleteAll();
        attempts.deleteAll();
        mongo.remove(new Query(), RegistrationAttempt.class);
    }

    /** Cookie visiteur obtenu comme un navigateur : premier appel à /api/auth (jeton CSRF) depuis l'adresse partagée. */
    private Cookie newBrowser() throws Exception {
        Cookie cookie = mvc.perform(get("/api/auth/csrf").with(request -> {
            request.setRemoteAddr(PROXY);
            request.addHeader(ClientAddresses.SHARED_HEADER, SECRET);
            return request;
        })).andExpect(status().isOk()).andReturn().getResponse().getCookie(VisitorCookies.COOKIE_NAME);
        assertThat(cookie).isNotNull();
        assertThat(cookie.isHttpOnly()).isTrue();
        return cookie;
    }

    /**
     * Navigateur identifié depuis plus longtemps que la maturité (visiteur qui a parcouru le site avant de
     * s'inscrire) : son cookie, obtenu du serveur, est re-signé avec une date d'émission vieille d'une heure.
     */
    private Cookie matureBrowser() throws Exception {
        String value = newBrowser().getValue();
        String id = value.substring(0, value.indexOf('.'));
        return new Cookie(VisitorCookies.COOKIE_NAME, visitors.value(id, Instant.now().minus(Duration.ofHours(1))));
    }

    private ResultActions register(String email, String header, Cookie browser) throws Exception {
        return mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .with(request -> {
                    request.setRemoteAddr(PROXY);
                    if (header != null) {
                        request.addHeader(ClientAddresses.SHARED_HEADER, header);
                    }
                    if (browser != null) {
                        request.setCookies(browser);
                    }
                    return request;
                })
                .content(json.writeValueAsString(new RegisterRequest(email, "secret123456"))));
    }

    private ResultActions login(String email, String password, String header, Cookie browser) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .with(request -> {
                    request.setRemoteAddr(PROXY);
                    if (header != null) {
                        request.addHeader(ClientAddresses.SHARED_HEADER, header);
                    }
                    if (browser != null) {
                        request.setCookies(browser);
                    }
                    return request;
                })
                .content(json.writeValueAsString(new LoginRequest(email, password))));
    }

    @Test
    void theVisitorCookieIsOnlyIssuedBehindASharedAddress() throws Exception {
        newBrowser();
        assertThat(mvc.perform(get("/api/auth/csrf").with(request -> {
            request.setRemoteAddr(PROXY);
            return request;
        })).andReturn().getResponse().getCookie(VisitorCookies.COOKIE_NAME)).isNull();
        // Navigateur déjà identifié : pas de nouveau cookie.
        Cookie browser = newBrowser();
        assertThat(mvc.perform(get("/api/auth/csrf").with(request -> {
            request.setRemoteAddr(PROXY);
            request.addHeader(ClientAddresses.SHARED_HEADER, SECRET);
            request.setCookies(browser);
            return request;
        })).andReturn().getResponse().getCookie(VisitorCookies.COOKIE_NAME)).isNull();
    }

    @Test
    void eachBrowserBehindASharedAddressHasItsOwnLimitUnderACommonCap() throws Exception {
        Cookie first = matureBrowser();
        for (int i = 0; i < 3; i++) {
            register("first" + i + "@example.com", SECRET, first).andExpect(status().isCreated());
        }
        register("first3@example.com", SECRET, first).andExpect(status().isTooManyRequests());

        // Un autre navigateur derrière le même proxy n'est pas touché par la limite du premier.
        Cookie second = matureBrowser();
        for (int i = 0; i < 3; i++) {
            register("second" + i + "@example.com", SECRET, second).andExpect(status().isCreated());
        }
        // Plafond de l'adresse entière (6) atteint : un client qui change de cookie ne va pas plus loin.
        register("third0@example.com", SECRET, matureBrowser()).andExpect(status().isTooManyRequests());
    }

    @Test
    void aClientThatDiscardsItsCookiesSharesTheLimitOfNewVisitors() throws Exception {
        // Un cookie neuf à chaque requête : pas de limite neuve, le compteur commun des nouveaux visiteurs s'applique.
        for (int i = 0; i < 4; i++) {
            register("discard" + i + "@example.com", SECRET, newBrowser()).andExpect(status().isCreated());
        }
        register("discard4@example.com", SECRET, newBrowser()).andExpect(status().isTooManyRequests());
        assertThat(mongo.findById("shared|" + PROXY + "|v|new", RegistrationAttempt.class)).isNotNull();
        // Les requêtes sans cookie ont leur propre compteur commun : pas touchées par les nouveaux visiteurs.
        assertThat(mongo.findById("shared|" + PROXY + "|v|none", RegistrationAttempt.class)).isNull();
        register("script@example.com", SECRET, null).andExpect(status().isCreated());
        // Un navigateur identifié depuis plus longtemps garde sa propre limite (dernière place du plafond : 6).
        register("regular@example.com", SECRET, matureBrowser()).andExpect(status().isCreated());
    }

    @Test
    void requestsWithoutVisitorCookieDoNotExhaustTheLimitOfNewVisitors() throws Exception {
        for (int i = 0; i < 3; i++) {
            register("script" + i + "@example.com", SECRET, null).andExpect(status().isCreated());
        }
        register("script3@example.com", SECRET, null).andExpect(status().isTooManyRequests());
        // Un vrai nouveau visiteur (cookie reçu à l'instant) s'inscrit malgré les scripts sans cookie.
        register("newcomer@example.com", SECRET, newBrowser()).andExpect(status().isCreated());
        register("browser@example.com", SECRET, matureBrowser()).andExpect(status().isCreated());
    }

    @Test
    void aForgedOrLegacySharedHeaderGetsTheOrdinaryPerAddressLimit() throws Exception {
        for (int i = 0; i < 3; i++) {
            register("forged" + i + "@example.com", "1", null).andExpect(status().isCreated());
        }
        register("forged3@example.com", "forged-" + SECRET, null).andExpect(status().isTooManyRequests());
        assertThat(mongo.findById("shared|" + PROXY, RegistrationAttempt.class)).isNull();
    }

    @Test
    void aBrowserLockedOutOfAnAccountDoesNotLockOtherVisitorsOfTheSharedAddress() throws Exception {
        Accounts.register(mvc, mailer, "ada@example.com", "secret123456");
        Cookie attacker = newBrowser();
        for (int i = 0; i < 4; i++) {
            login("ada@example.com", "wrong-guess-123", SECRET, attacker).andExpect(status().isUnauthorized());
        }
        login("ada@example.com", "wrong-guess-123", SECRET, attacker).andExpect(status().isTooManyRequests());
        login("ada@example.com", "secret123456", SECRET, attacker).andExpect(status().isTooManyRequests());

        // Le titulaire, autre navigateur derrière le même proxy, sans appareil de confiance : connexion possible.
        login("ada@example.com", "secret123456", SECRET, matureBrowser()).andExpect(status().isOk());
        assertThat(attempts.findById(LoginAttemptService.ipKey(PROXY))).isEmpty();
    }

    @Test
    void aSharedAddressIsNeverLockedAsAWholeAtLogin() throws Exception {
        Accounts.register(mvc, mailer, "ada@example.com", "secret123456");
        Cookie browser = newBrowser();
        for (int i = 0; i < 5; i++) {
            login("user" + i + "@example.com", "wrong-guess-123", SECRET, browser).andExpect(status().isUnauthorized());
        }
        assertThat(attempts.findById(LoginAttemptService.ipKey(PROXY))).isEmpty();

        // Sans le secret, la même adresse est bloquée après 3 échecs.
        for (int i = 0; i < 2; i++) {
            login("other" + i + "@example.com", "wrong-guess-123", "1", null).andExpect(status().isUnauthorized());
        }
        login("other2@example.com", "wrong-guess-123", "1", null).andExpect(status().isTooManyRequests());
    }
}
