package com.learnai.mail;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Emails à lien : le jeton est aussi donné comme code à coller (lien inutilisable sur un autre hôte). */
class EmailContentTest {

    @Test
    void theTokenOfTheLinkIsTheCode() {
        assertThat(EmailCode.of("http://localhost:8080/test/learn-ai/verify-email?token=abc_DEF-123"))
                .contains("abc_DEF-123");
        assertThat(EmailCode.of("https://x.org/reset-password?a=1&token=t%2Bk")).contains("t+k");
        assertThat(EmailCode.of("https://x.org/")).isEmpty();
        assertThat(EmailCode.of("https://x.org/verify-email?token=")).isEmpty();
        assertThat(EmailCode.of("not a uri ^")).isEmpty();
        assertThat(EmailCode.of(null)).isEmpty();
    }

    @Test
    void verificationAndResetEmailsCarryTheCodeUnderTheLink() {
        String link = "http://localhost:8080/test/learn-ai/verify-email?token=abc_DEF-123";
        String verification = VerificationEmail.body(link);
        assertThat(verification).contains(link).contains("paste this code:\n\nabc_DEF-123\n")
                .contains("verify-email").contains("Enter the code from the email");

        String reset = PasswordResetEmail.body("https://x.org/reset-password?token=r3s3t");
        assertThat(reset).contains("paste this code:\n\nr3s3t\n").contains("reset-password");
    }

    @Test
    void anEmailWithoutTokenHasNoCodeParagraph() {
        assertThat(VerificationEmail.body("https://x.org/")).doesNotContain("paste this code")
                .contains("https://x.org/\n\nThis link can be used once");
    }

    @Test
    void theValidityIsWrittenFromTheDuration() {
        assertThat(LinkValidity.describe(java.time.Duration.ofDays(1))).isEqualTo("24 hours");
        assertThat(LinkValidity.describe(java.time.Duration.ofHours(1))).isEqualTo("1 hour");
        assertThat(LinkValidity.describe(java.time.Duration.ofMinutes(90))).isEqualTo("1 hour 30 minutes");
        assertThat(LinkValidity.describe(java.time.Duration.ofMinutes(1))).isEqualTo("1 minute");
        assertThat(LinkValidity.describe(java.time.Duration.ofMinutes(45))).isEqualTo("45 minutes");
        assertThat(LinkValidity.describe(java.time.Duration.ofDays(7))).isEqualTo("7 days");
        assertThat(LinkValidity.describe(java.time.Duration.ofHours(36))).isEqualTo("36 hours");
        assertThat(LinkValidity.describe(java.time.Duration.ofSeconds(30))).isEqualTo("30 seconds");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> LinkValidity.describe(java.time.Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(VerificationEmail.body("https://x.org/", java.time.Duration.ofHours(48)))
                .contains("expires in 2 days.");
        assertThat(PasswordResetEmail.body("https://x.org/", java.time.Duration.ofMinutes(15)))
                .contains("expires in 15 minutes.");
        // Défauts = configuration par défaut (P1D, PT1H).
        assertThat(VerificationEmail.body("https://x.org/")).contains("expires in 24 hours.");
        assertThat(PasswordResetEmail.body("https://x.org/")).contains("expires in 1 hour.");
    }
}
