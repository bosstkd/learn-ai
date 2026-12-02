package com.learnai.mail;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

/** Envoi SMTP réel (MAIL_HOST renseigné). */
public class SmtpVerificationMailer implements VerificationMailer {

    private final JavaMailSender sender;
    private final String from;
    private final String fromName;

    public SmtpVerificationMailer(JavaMailSender sender, String from, String fromName) {
        this.sender = sender;
        this.from = from;
        this.fromName = fromName;
    }

    @Override
    public void sendVerification(String to, String link) {
        send(to, VerificationEmail.SUBJECT, VerificationEmail.body(link));
    }

    @Override
    public void sendAccountExists(String to, String appUrl) {
        send(to, AccountExistsEmail.SUBJECT, AccountExistsEmail.body(appUrl));
    }

    @Override
    public void sendPasswordReset(String to, String link) {
        send(to, PasswordResetEmail.SUBJECT, PasswordResetEmail.body(link));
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
