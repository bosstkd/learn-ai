package com.learnai.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.i18n.ContentLanguage;
import com.learnai.mail.EmailLinks;
import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import java.net.URI;
import java.util.Map;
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
 * Story #132 : les liens des emails portent la langue du COMPTE ({@code &lang=fr|en}, {@link EmailLinks}) ; le jeton
 * reste utilisable et le contenu ouvert depuis le lien (langue du lien = langue affichée, puis langue du compte)
 * est servi dans cette langue. Vérifié pour un compte FR et un compte EN.
 */
@SpringBootTest
@AutoConfigureMockMvc
class AccountLanguageLinksIntegrationTest {

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private MockMvc mvc;
    @Autowired
    private RecordingMailer mailer;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private UserRepository users;

    @BeforeEach
    void setUp() {
        users.deleteAll();
        mailer.clear();
    }

    private String registerWith(String email, String locale) throws Exception {
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", "secret123456",
                        "locale", locale)))).andExpect(status().isCreated());
        return mailer.last(email).orElseThrow().link();
    }

    private static String langOf(String link) {
        String query = URI.create(link).getRawQuery();
        for (String pair : query.split("&")) {
            if (pair.startsWith(EmailLinks.LANGUAGE_PARAM + "=")) {
                return pair.substring(EmailLinks.LANGUAGE_PARAM.length() + 1);
            }
        }
        return null;
    }

    @Test
    void verificationAndResetLinksCarryTheLanguageOfTheAccount() throws Exception {
        String fr = registerWith("ada-fr@example.com", "fr");
        String en = registerWith("bob-en@example.com", "en");
        assertThat(fr).startsWith("http://localhost/verify-email?token=").endsWith("&lang=fr");
        assertThat(en).startsWith("http://localhost/verify-email?token=").endsWith("&lang=en");

        // le jeton du lien reste valable (lang après le jeton)
        var session = Accounts.verify(mvc, mailer, "ada-fr@example.com");
        assertThat(Sessions.token(session)).isNotBlank();

        Accounts.verify(mvc, mailer, "bob-en@example.com");
        mvc.perform(post("/api/auth/forgot-password").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"bob-en@example.com\"}")).andExpect(status().isAccepted());
        assertThat(mailer.passwordResets("bob-en@example.com").get(0).link())
                .startsWith("http://localhost/reset-password?token=").endsWith("&lang=en");
    }

    @Test
    void theContentOpenedFromTheLinkIsInTheLanguageOfTheAccount() throws Exception {
        for (String locale : new String[] {"fr", "en"}) {
            String email = "reader-" + locale + "@example.com";
            String link = registerWith(email, locale);
            var session = Sessions.cookie(Sessions.token(Accounts.verify(mvc, mailer, email)));
            String lang = langOf(link);
            assertThat(lang).isEqualTo(locale);
            // le front envoie la langue affichée (celle du lien) ; sans en-tête, la langue du compte s'applique
            for (boolean withHeader : new boolean[] {true, false}) {
                var request = get("/api/roadmap").cookie(session);
                if (withHeader) {
                    request.header(ContentLanguage.HEADER, lang);
                }
                String body = mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse()
                        .getContentAsString();
                assertThat(json.readTree(body).at("/localization/language").asText()).as(locale + " " + withHeader)
                        .isEqualTo(locale);
            }
        }
    }

    @Test
    void theExistingAccountNoticeLinksCarryTheLanguageOfTheAccount() throws Exception {
        for (String locale : new String[] {"fr", "en"}) {
            String email = "again-" + locale + "@example.com";
            registerWith(email, locale);
            Accounts.verify(mvc, mailer, email);
            // nouvelle inscription avec le même email, depuis un navigateur dans l'AUTRE langue
            String other = locale.equals("fr") ? "en" : "fr";
            mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("email", email, "password", "secret123456",
                            "locale", other)))).andExpect(status().isCreated());
            String home = mailer.accountNotices(email).get(0).link();
            assertThat(home).isEqualTo("http://localhost/?lang=" + locale);
            assertThat(com.learnai.mail.EmailTemplates.accountExistsLinks(home)).containsExactly(
                    "http://localhost/login?lang=" + locale, "http://localhost/forgot-password?lang=" + locale);
        }
    }
}
