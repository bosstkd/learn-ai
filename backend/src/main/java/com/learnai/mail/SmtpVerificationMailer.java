package com.learnai.mail;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

/**
 * Envoi SMTP réel (MAIL_HOST renseigné). Les durées de validité écrites dans les emails sont celles de la
 * configuration ({@code EMAIL_VERIFICATION_TTL}, {@code PASSWORD_RESET_TTL}) ; constructeur 3 arguments = défauts.
 */
public class SmtpVerificationMailer implements VerificationMailer {

    private final JavaMailSender sender;
    private final String from;
    private final String fromName;
    private final Duration verificationValidity;
    private final Duration passwordResetValidity;

    public SmtpVerificationMailer(JavaMailSender sender, String from, String fromName) {
        this(sender, from, fromName, VerificationEmail.DEFAULT_VALIDITY, PasswordResetEmail.DEFAULT_VALIDITY);
    }

    public SmtpVerificationMailer(JavaMailSender sender, String from, String fromName,
                                  Duration verificationValidity, Duration passwordResetValidity) {
        this.sender = sender;
        this.from = from;
        this.fromName = fromName;
        // Refus au démarrage d'une durée inutilisable (plutôt qu'à l'envoi du premier email).
        LinkValidity.describe(verificationValidity);
        LinkValidity.describe(passwordResetValidity);
        this.verificationValidity = verificationValidity;
        this.passwordResetValidity = passwordResetValidity;
    }

    @Override
    public void sendVerification(String to, String link) {
        send(to, VerificationEmail.SUBJECT, VerificationEmail.body(link, verificationValidity));
    }

    @Override
    public void sendAccountExists(String to, String appUrl) {
        send(to, AccountExistsEmail.SUBJECT, AccountExistsEmail.body(appUrl));
    }

    @Override
    public void sendPasswordReset(String to, String link) {
        send(to, PasswordResetEmail.SUBJECT, PasswordResetEmail.body(link, passwordResetValidity));
    }

    @Override
    public void sendOperatorAlert(String to, String text) {
        send(to, OperatorAlertEmail.SUBJECT, text);
    }

    private void send(String to, String subject, String body) {
        try {
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, StandardCharsets.UTF_8.name());
            if (fromName == null || fromName.isBlank()) {
                helper.setFrom(from);
            } else {
                helper.setFrom(from, fromName);
            }
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(body, false);
            sender.send(message);
        } catch (MailException | MessagingException | UnsupportedEncodingException e) {
            throw new MailDeliveryException("Email could not be sent.", e);
        }
    }
}
