package com.learnai.mail;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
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
    private final EmailTemplates templates;

    public SmtpVerificationMailer(JavaMailSender sender, String from, String fromName) {
        this(sender, from, fromName, VerificationEmail.DEFAULT_VALIDITY, PasswordResetEmail.DEFAULT_VALIDITY);
    }

    public SmtpVerificationMailer(JavaMailSender sender, String from, String fromName,
                                  Duration verificationValidity, Duration passwordResetValidity) {
        this(sender, from, fromName, verificationValidity, passwordResetValidity, EmailTemplates.standalone());
    }

    /** Story #117 : textes lus par le {@code MessageSource} de l'application ({@link EmailTemplates}). */
    public SmtpVerificationMailer(JavaMailSender sender, String from, String fromName,
                                  Duration verificationValidity, Duration passwordResetValidity,
                                  EmailTemplates templates) {
        this.templates = templates;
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
        sendVerification(to, link, EmailContext.ENGLISH);
    }

    @Override
    public void sendVerification(String to, String link, EmailContext context) {
        send(to, templates.verification(link, verificationValidity, context), context);
    }

    @Override
    public void sendAccountExists(String to, String appUrl) {
        sendAccountExists(to, appUrl, EmailContext.ENGLISH);
    }

    @Override
    public void sendAccountExists(String to, String appUrl, EmailContext context) {
        send(to, templates.accountExists(appUrl, context), context);
    }

    @Override
    public void sendPasswordReset(String to, String link) {
        sendPasswordReset(to, link, EmailContext.ENGLISH);
    }

    @Override
    public void sendPasswordReset(String to, String link, EmailContext context) {
        send(to, templates.passwordReset(link, passwordResetValidity, context), context);
    }

    @Override
    public void sendReviewReminder(String to, String link, int dueCount, EmailContext context) {
        sendReviewReminder(to, link, null, dueCount, context);
    }

    @Override
    public void sendReviewReminder(String to, String link, String unsubscribeLink, int dueCount,
                                   EmailContext context) {
        sendReviewReminder(to, link, unsubscribeLink, null, dueCount, context);
    }

    @Override
    public void sendReviewReminder(String to, String link, String unsubscribeLink, String courseLink, int dueCount,
                                   EmailContext context) {
        sendReviewReminder(to, link, unsubscribeLink, courseLink, dueCount, 0, context);
    }

    @Override
    public void sendReviewReminder(String to, String link, String unsubscribeLink, String courseLink, int dueCount,
                                   int streak, EmailContext context) {
        String oneClick = EmailLinks.oneClickUnsubscribe(unsubscribeLink);
        send(to, templates.reviewReminder(link, unsubscribeLink, courseLink, dueCount, streak, context), context,
                oneClick == null
                ? Map.of()
                : Map.of(LIST_UNSUBSCRIBE, "<" + oneClick + ">", LIST_UNSUBSCRIBE_POST, ONE_CLICK));
    }

    /** Story #146 : en-têtes de désinscription en un clic (RFC 2369 / RFC 8058). */
    public static final String LIST_UNSUBSCRIBE = "List-Unsubscribe";
    public static final String LIST_UNSUBSCRIBE_POST = "List-Unsubscribe-Post";
    public static final String ONE_CLICK = "List-Unsubscribe=One-Click";

    private void send(String to, EmailTemplates.RenderedEmail email, EmailContext context) {
        send(to, email, context, Map.of());
    }

    /** Story #152 : emails aux apprenants = multipart texte + HTML (charte v2, styles inline, thème clair). */
    private void send(String to, EmailTemplates.RenderedEmail email, EmailContext context,
                      Map<String, String> headers) {
        send(to, email.subject(), email.body(), templates.html(email, context), headers);
    }

    @Override
    public void sendOperatorAlert(String to, String text) {
        send(to, OperatorAlertEmail.SUBJECT, text);
    }

    private void send(String to, String subject, String body) {
        send(to, subject, body, null, Map.of());
    }

    /** {@code html} null = texte seul (alertes à l'exploitant). */
    private void send(String to, String subject, String body, String html, Map<String, String> headers) {
        try {
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, html != null, StandardCharsets.UTF_8.name());
            if (fromName == null || fromName.isBlank()) {
                helper.setFrom(from);
            } else {
                helper.setFrom(from, fromName);
            }
            helper.setTo(to);
            helper.setSubject(subject);
            if (html == null) {
                helper.setText(body, false);
            } else {
                helper.setText(body, html);
            }
            for (Map.Entry<String, String> header : headers.entrySet()) {
                message.setHeader(header.getKey(), header.getValue());
            }
            sender.send(message);
        } catch (MailException | MessagingException | UnsupportedEncodingException e) {
            throw new MailDeliveryException("Email could not be sent.", e);
        }
    }
}
