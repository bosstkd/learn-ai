package com.learnai.mail;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;

/** Story #132 : liens d'email portant la langue du compte (vérification, réinitialisation, rappels #32/#62). */
class EmailLinksTest {

    private static final String BASE = "https://learn.example.org/test/learn-ai/";

    @Test
    void theLanguageOfTheAccountIsAddedAfterTheOtherParameters() {
        assertThat(EmailLinks.of(BASE, "verify-email", Map.of("token", "abc_D-1"), "fr"))
                .isEqualTo(BASE + "verify-email?token=abc_D-1&lang=fr");
        assertThat(EmailLinks.of(BASE, "verify-email", Map.of("token", "abc"), "EN"))
                .isEqualTo(BASE + "verify-email?token=abc&lang=en");
        assertThat(EmailCode.of(EmailLinks.of(BASE, "reset-password", Map.of("token", "t+k"), "fr"))).contains("t+k");
    }

    @Test
    void anAccountWithoutASupportedLanguageGetsNoParameter() {
        assertThat(EmailLinks.of(BASE, "verify-email", Map.of("token", "abc"), null))
                .isEqualTo(BASE + "verify-email?token=abc");
        assertThat(EmailLinks.of(BASE, "reviews", Map.of(), "de")).isEqualTo(BASE + "reviews");
        assertThat(EmailLinks.language(" fr ")).isEqualTo("fr");
        assertThat(EmailLinks.language("es")).isNull();
    }

    @Test
    void reminderLinksOpenTheContentInTheLanguageOfTheAccount() {
        assertThat(EmailLinks.reviews(BASE, null, "fr")).isEqualTo(BASE + "reviews?lang=fr");
        assertThat(EmailLinks.reviews(BASE, "data roadmap", "en")).isEqualTo(BASE + "reviews?roadmap=data+roadmap&lang=en");
        assertThat(EmailLinks.course(BASE, "python-basics", 2, "fr"))
                .isEqualTo(BASE + "courses/python-basics?section=2&lang=fr");
        assertThat(EmailLinks.course(BASE, "python-basics", null, "en")).isEqualTo(BASE + "courses/python-basics?lang=en");
    }
}
