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
}
