package com.learnai.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.user.UserRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Attaque répartie sur de nombreuses adresses IP et proxy/NAT partagé : plafond d'échecs par compte toutes IP
 * confondues (6 ici) pour les appareils inconnus, limite par IP (8 ici), et appareil de confiance (cookie
 * {@link TrustedDevices#COOKIE_NAME} posé par une connexion réussie) qui échappe à ces deux blocages.
 */
@SpringBootTest(properties = {"app.login.account-max-failures=6", "app.login.ip-max-failures=8"})
@AutoConfigureMockMvc
class LoginDistributedAttackIntegrationTest {

    private static final String PASSWORD = "secret123456";
    private static final String HOME = "198.51.100.7";
    private static final String SHARED_PROXY = "10.0.0.1";
    private static final String DISTRIBUTED_LOCK = "Too many failed login attempts on this account, try again in "
            + "15 minutes. You can still log in from a device you have already used.";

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
    private ObjectMapper objectMapper;

    @Autowired
    private TrustedDevices trustedDevices;

    @Autowired
    private LoginAttemptService loginAttempts;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        attempts.deleteAll();
        Accounts.register(mvc, mailer, "ada@example.com", PASSWORD);
        Accounts.register(mvc, mailer, "bob@example.com", PASSWORD);
        attempts.deleteAll();
    }

    private ResultActions login(String email, String password, String ip, Cookie... cookies) throws Exception {
        var request = post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .with(r -> {
                    r.setRemoteAddr(ip);
                    return r;
                })
                .content(objectMapper.writeValueAsString(new LoginRequest(email, password)));
        if (cookies.length > 0) {
            request.cookie(cookies);
        }
        return mvc.perform(request);
    }

    /** Connexion réussie depuis le navigateur habituel : renvoie le cookie d'appareil de confiance. */
    private Cookie trustedDeviceOf(String email) throws Exception {
        MvcResult result = login(email, PASSWORD, HOME).andExpect(status().isOk()).andReturn();
        Cookie cookie = result.getResponse().getCookie(TrustedDevices.COOKIE_NAME);
        assertThat(cookie).isNotNull();
        return cookie;
    }

    @Test
    void aSuccessfulLoginMarksTheBrowserAsATrustedDevice() throws Exception {
        MvcResult result = login("ada@example.com", PASSWORD, HOME).andExpect(status().isOk()).andReturn();
        Cookie cookie = result.getResponse().getCookie(TrustedDevices.COOKIE_NAME);
        assertThat(cookie).isNotNull();
        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(cookie.getAttribute("SameSite")).isEqualTo("Strict");
        assertThat(cookie.getMaxAge()).isEqualTo(90 * 24 * 3600);
        assertThat(trustedDevices.recognise(withCookie(cookie), "ada@example.com")).isPresent();
        // Signé pour un email : il ne vaut rien pour un autre compte, ni falsifié.
        assertThat(trustedDevices.recognise(withCookie(cookie), "bob@example.com")).isEmpty();
        Cookie forged = new Cookie(TrustedDevices.COOKIE_NAME, cookie.getValue().substring(0, cookie.getValue().length() - 2) + "xx");
        assertThat(trustedDevices.recognise(withCookie(forged), "ada@example.com")).isEmpty();

        // Nouvelle connexion depuis ce navigateur : même appareil (identifiant conservé).
        Cookie again = login("ada@example.com", PASSWORD, HOME, cookie).andReturn().getResponse()
                .getCookie(TrustedDevices.COOKIE_NAME);
        assertThat(again.getValue().split("\\.")[0]).isEqualTo(cookie.getValue().split("\\.")[0]);
    }

    @Test
    void anAttackFromManyAddressesLocksTheAccountForUnknownDevicesOnly() throws Exception {
        Cookie device = trustedDeviceOf("ada@example.com");
        // 2 essais par adresse : jamais 5 par couple compte/IP ni 8 par IP, mais 6 au total sur le compte.
        for (int i = 0; i < 5; i++) {
            login("ada@example.com", "guess" + i, "203.0.113." + (i / 2 + 1)).andExpect(status().isUnauthorized());
        }
        login("ada@example.com", "guess5", "203.0.113.200")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.message").value(DISTRIBUTED_LOCK));

        // L'attaquant ne gagne rien à changer d'adresse, même avec le bon mot de passe...
        login("ada@example.com", PASSWORD, "203.0.113.201").andExpect(status().isTooManyRequests());
        // ... le titulaire se connecte depuis son appareil habituel, quelle que soit son adresse...
        login("ada@example.com", PASSWORD, "192.0.2.99", device).andExpect(status().isOk());
        // ... et les autres comptes ne sont pas touchés.
        login("bob@example.com", PASSWORD, "203.0.113.202").andExpect(status().isOk());
    }

    @Test
    void behindASharedProxyKnownDevicesStillLogInWhenTheAddressIsBlocked() throws Exception {
        Cookie adaDevice = trustedDeviceOf("ada@example.com");
        for (int i = 0; i < 8; i++) {
            login("user" + i + "@example.com", "guess", SHARED_PROXY);
        }
        // Adresse partagée bloquée : un appareil inconnu est refusé...
        login("bob@example.com", PASSWORD, SHARED_PROXY).andExpect(status().isTooManyRequests());
        // ... un appareil de confiance passe.
        login("ada@example.com", PASSWORD, SHARED_PROXY, adaDevice).andExpect(status().isOk());
    }

    @Test
    void aTrustedDeviceHasItsOwnCounterAndDoesNotFeedTheSharedOnes() throws Exception {
        Cookie device = trustedDeviceOf("ada@example.com");
        for (int i = 0; i < 4; i++) {
            login("ada@example.com", "guess", SHARED_PROXY, device).andExpect(status().isUnauthorized());
        }
        assertThat(attempts.findById(LoginAttemptService.ipKey(SHARED_PROXY))).isEmpty();
        assertThat(attempts.findById(LoginAttemptService.accountWideKey("ada@example.com"))).isEmpty();
        // 5e échec consécutif : l'appareil est bloqué (pas de passe-droit illimité avec un cookie volé).
        login("ada@example.com", "guess", SHARED_PROXY, device).andExpect(status().isTooManyRequests());
        login("ada@example.com", PASSWORD, SHARED_PROXY, device).andExpect(status().isTooManyRequests());
        // Sans le cookie, depuis une autre adresse : compteurs ordinaires, rien de bloqué.
        login("ada@example.com", PASSWORD, HOME).andExpect(status().isOk());
    }

    @Test
    void aDeviceTrustedForAnotherAccountGivesNoAdvantage() throws Exception {
        Cookie bobDevice = trustedDeviceOf("bob@example.com");
        for (int i = 0; i < 6; i++) {
            login("ada@example.com", "guess", "203.0.113." + (i + 10), bobDevice);
        }
        login("ada@example.com", PASSWORD, "203.0.113.50", bobDevice).andExpect(status().isTooManyRequests());
    }

    @Test
    void confirmingTheEmailClearsTheAccountWideAndDeviceCounters() throws Exception {
        Cookie device = trustedDeviceOf("ada@example.com");
        login("ada@example.com", "guess", "203.0.113.1").andExpect(status().isUnauthorized());
        login("ada@example.com", "guess", HOME, device).andExpect(status().isUnauthorized());
        assertThat(attempts.findById(LoginAttemptService.accountWideKey("ada@example.com"))).isPresent();

        loginAttempts.clearAccount("ada@example.com");
        assertThat(attempts.findAll()).extracting(LoginAttempt::getId)
                .containsExactly(LoginAttemptService.ipKey("203.0.113.1"));
    }

    private static MockHttpServletRequest withCookie(Cookie cookie) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(cookie);
        return request;
    }
}
