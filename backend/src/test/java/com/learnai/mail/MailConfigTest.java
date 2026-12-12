package com.learnai.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.time.Duration;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

class MailConfigTest {

    private final MailConfig config = new MailConfig();

    private VerificationMailer mailer(String host, String username, String from) {
        return config.verificationMailer(host, 587, "smtp", username, "pw", from, "learn AI",
                true, true, false, false, Duration.ofSeconds(10), Duration.ofDays(1), Duration.ofHours(1));
    }

    @Test
    void withoutHostLinksAreOnlyLogged() {
        assertThat(mailer("", "", "")).isInstanceOf(LoggingVerificationMailer.class);
    }

    @Test
    void withHostSmtpIsUsedAndASenderIsRequired() {
        assertThat(mailer("smtp.example.org", "user", "noreply@example.org"))
                .isInstanceOf(SmtpVerificationMailer.class);
        assertThatThrownBy(() -> mailer("smtp.example.org", "", ""))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("MAIL_ADDRESS");
    }

    @Test
    void port587UsesMandatoryStarttls() {
        JavaMailSenderImpl sender = MailConfig.sender("smtp.example.org", 587, "smtp", "user", "pw",
                true, true, false, false, Duration.ofSeconds(5));

        Properties props = sender.getJavaMailProperties();
        assertThat(sender.getHost()).isEqualTo("smtp.example.org");
        assertThat(sender.getPort()).isEqualTo(587);
        assertThat(sender.getUsername()).isEqualTo("user");
        assertThat(props.getProperty("mail.smtp.auth")).isEqualTo("true");
        assertThat(props.getProperty("mail.smtp.starttls.enable")).isEqualTo("true");
        assertThat(props.getProperty("mail.smtp.starttls.required")).isEqualTo("true");
        assertThat(props.getProperty("mail.smtp.ssl.enable")).isEqualTo("false");
        assertThat(props.getProperty("mail.smtp.connectiontimeout")).isEqualTo("5000");
        assertThat(props.getProperty("mail.debug")).isEqualTo("false");
    }

    @Test
    void port465UsesImplicitTls() {
        Properties props = MailConfig.sender("smtp.example.org", 465, "smtp", "user", "pw",
                true, true, true, true, Duration.ofSeconds(5)).getJavaMailProperties();
        assertThat(props.getProperty("mail.smtp.ssl.enable")).isEqualTo("true");
        assertThat(props.getProperty("mail.smtp.starttls.enable")).isEqualTo("false");
        assertThat(props.getProperty("mail.debug")).isEqualTo("true");
    }

    @Test
    void smtpMailerSendsTheLinkInEnglish() throws Exception {
        JavaMailSender sender = mock(JavaMailSender.class);
        when(sender.createMimeMessage()).thenAnswer(i -> new MimeMessage(Session.getInstance(new Properties())));

        new SmtpVerificationMailer(sender, "noreply@example.org", "learn AI")
                .sendVerification("ada@example.com", "https://x.org/verify-email?token=abc");

        ArgumentCaptor<MimeMessage> sent = ArgumentCaptor.forClass(MimeMessage.class);
        verify(sender).send(sent.capture());
        MimeMessage message = sent.getValue();
        assertThat(message.getSubject()).isEqualTo(VerificationEmail.SUBJECT);
        assertThat(((InternetAddress) message.getFrom()[0]).getAddress()).isEqualTo("noreply@example.org");
        assertThat(message.getAllRecipients()[0].toString()).isEqualTo("ada@example.com");
        assertThat(com.learnai.support.MimeBodies.plain(message))
                .contains("https://x.org/verify-email?token=abc").contains("Confirm".toLowerCase());
    }

    @Test
    void smtpMailerSendsTheAccountExistsNoticeInEnglish() throws Exception {
        JavaMailSender sender = mock(JavaMailSender.class);
        when(sender.createMimeMessage()).thenAnswer(i -> new MimeMessage(Session.getInstance(new Properties())));

        new SmtpVerificationMailer(sender, "noreply@example.org", "learn AI")
                .sendAccountExists("ada@example.com", "https://x.org/");

        ArgumentCaptor<MimeMessage> sent = ArgumentCaptor.forClass(MimeMessage.class);
        verify(sender).send(sent.capture());
        assertThat(sent.getValue().getSubject()).isEqualTo(AccountExistsEmail.SUBJECT);
        assertThat(com.learnai.support.MimeBodies.plain(sent.getValue()))
                .contains("https://x.org/login").contains("https://x.org/forgot-password").contains("already exists")
                .doesNotContain("administrator");
    }

    /** Dette « durées en dur » : le texte suit EMAIL_VERIFICATION_TTL et PASSWORD_RESET_TTL. */
    @Test
    void theValidityWrittenInTheEmailsFollowsTheConfiguredTtls() throws Exception {
        JavaMailSender sender = mock(JavaMailSender.class);
        when(sender.createMimeMessage()).thenAnswer(i -> new MimeMessage(Session.getInstance(new Properties())));
        VerificationMailer mailer = config.verificationMailer("smtp.example.org", 587, "smtp", "user", "pw",
                "noreply@example.org", "learn AI", true, true, false, false, Duration.ofSeconds(10),
                Duration.ofDays(3), Duration.ofMinutes(30));
        // Bean réel : on remplace seulement le serveur SMTP pour capter les messages.
        SmtpVerificationMailer smtp = new SmtpVerificationMailer(sender, "noreply@example.org", "learn AI",
                Duration.ofDays(3), Duration.ofMinutes(30));
        assertThat(mailer).isInstanceOf(SmtpVerificationMailer.class);

        smtp.sendVerification("ada@example.com", "https://x.org/verify-email?token=abc");
        smtp.sendPasswordReset("ada@example.com", "https://x.org/reset-password?token=def");

        ArgumentCaptor<MimeMessage> sent = ArgumentCaptor.forClass(MimeMessage.class);
        verify(sender, org.mockito.Mockito.times(2)).send(sent.capture());
        assertThat(com.learnai.support.MimeBodies.plain(sent.getAllValues().get(0))).contains("expires in 3 days.")
                .doesNotContain("24 hours");
        assertThat(com.learnai.support.MimeBodies.plain(sent.getAllValues().get(1))).contains("expires in 30 minutes.")
                .doesNotContain("1 hour");
        assertThatThrownBy(() -> config.verificationMailer("smtp.example.org", 587, "smtp", "user", "pw",
                "noreply@example.org", "learn AI", true, true, false, false, Duration.ofSeconds(10),
                Duration.ZERO, Duration.ofHours(1))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void smtpFailureIsReportedAsDeliveryFailure() {
        JavaMailSender sender = mock(JavaMailSender.class);
        when(sender.createMimeMessage()).thenAnswer(i -> new MimeMessage(Session.getInstance(new Properties())));
        doThrow(new MailSendException("down")).when(sender).send(any(MimeMessage.class));

        assertThatThrownBy(() -> new SmtpVerificationMailer(sender, "noreply@example.org", "")
                .sendVerification("ada@example.com", "https://x.org/verify-email?token=abc"))
                .isInstanceOf(MailDeliveryException.class);
    }
}
