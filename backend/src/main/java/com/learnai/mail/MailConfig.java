package com.learnai.mail;

import java.time.Duration;
import java.util.Properties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSenderImpl;

/**
 * Serveur SMTP configuré par variables d'environnement (MAIL_*). Le {@code JavaMailSender} est
 * construit ici plutôt que par l'auto-configuration {@code spring.mail.*} : pas d'indicateur de santé
 * « mail » (un SMTP indisponible ne rend pas l'application « DOWN ») et repli journal si MAIL_HOST est vide.
 */
@Configuration
public class MailConfig {

    private static final Logger LOG = LoggerFactory.getLogger(MailConfig.class);

    /**
     * Story #117 : textes des emails ({@code messages_fr|en.properties}) ; remplace l'auto-configuration de Spring
     * Boot (même nom de bean) pour fixer UTF-8, MessageFormat systématique et le repli ANGLAIS.
     */
    @Bean
    public org.springframework.context.MessageSource messageSource() {
        return EmailTemplates.newMessageSource();
    }

    @Bean
    public EmailTemplates emailTemplates(org.springframework.context.MessageSource messageSource) {
        return new EmailTemplates(messageSource);
    }

    /** Bean d'envoi : SMTP si {@code MAIL_HOST}, sinon journal ; textes des emails = {@link EmailTemplates}. */
    @Bean(name = "verificationMailer")
    public VerificationMailer mailer(EmailTemplates templates,
            @Value("${app.mail.host:}") String host,
            @Value("${app.mail.port:587}") int port,
            @Value("${app.mail.protocol:smtp}") String protocol,
            @Value("${app.mail.username:}") String username,
            @Value("${app.mail.password:}") String password,
            @Value("${app.mail.from:}") String from,
            @Value("${app.mail.from-name:learn AI}") String fromName,
            @Value("${app.mail.auth:true}") boolean auth,
            @Value("${app.mail.starttls:true}") boolean starttls,
            @Value("${app.mail.ssl:false}") boolean ssl,
            @Value("${app.mail.debug:false}") boolean debug,
            @Value("${app.mail.timeout:PT10S}") Duration timeout,
            @Value("${app.verification.token-ttl:P1D}") Duration verificationTtl,
            @Value("${app.password-reset.token-ttl:PT1H}") Duration passwordResetTtl) {
        return verificationMailer(templates, host, port, protocol, username, password, from, fromName,
                auth, starttls, ssl, debug, timeout, verificationTtl, passwordResetTtl);
    }

    /** Comme le bean, textes lus directement dans les fichiers de messages (tests). */
    public VerificationMailer verificationMailer(String host,
            int port,
            String protocol,
            String username,
            String password,
            String from,
            String fromName,
            boolean auth,
            boolean starttls,
            boolean ssl,
            boolean debug,
            Duration timeout,
            Duration verificationTtl,
            Duration passwordResetTtl) {
        return verificationMailer(EmailTemplates.standalone(), host, port, protocol, username, password, from, fromName,
                auth, starttls, ssl, debug, timeout, verificationTtl, passwordResetTtl);
    }

    VerificationMailer verificationMailer(EmailTemplates templates,
            String host,
            int port,
            String protocol,
            String username,
            String password,
            String from,
            String fromName,
            boolean auth,
            boolean starttls,
            boolean ssl,
            boolean debug,
            Duration timeout,
            Duration verificationTtl,
            Duration passwordResetTtl) {
        if (host.isBlank()) {
            LOG.warn("MAIL_HOST is not set: verification links are logged instead of being emailed.");
            return new LoggingVerificationMailer();
        }
        String sender = from.isBlank() ? username : from;
        if (sender.isBlank()) {
            throw new IllegalStateException("MAIL_ADDRESS (sender address) is required when MAIL_HOST is set.");
        }
        return new SmtpVerificationMailer(
                sender(host, port, protocol, username, password, auth, starttls, ssl, debug, timeout),
                sender, fromName, verificationTtl, passwordResetTtl, templates);
    }

    static JavaMailSenderImpl sender(String host, int port, String protocol, String username, String password,
                                     boolean auth, boolean starttls, boolean ssl, boolean debug,
                                     Duration timeout) {
        JavaMailSenderImpl mail = new JavaMailSenderImpl();
        mail.setHost(host.trim());
        mail.setPort(port);
        mail.setProtocol(protocol.trim());
        mail.setDefaultEncoding("UTF-8");
        if (!username.isBlank()) {
            mail.setUsername(username);
            mail.setPassword(password);
        }
        String p = "mail." + protocol.trim();
        Properties props = mail.getJavaMailProperties();
        props.put(p + ".auth", String.valueOf(auth));
        // 587 : STARTTLS obligatoire (pas d'envoi en clair) ; 465 : TLS implicite (MAIL_SSL=true).
        props.put(p + ".starttls.enable", String.valueOf(starttls && !ssl));
        props.put(p + ".starttls.required", String.valueOf(starttls && !ssl));
        props.put(p + ".ssl.enable", String.valueOf(ssl));
        props.put(p + ".ssl.checkserveridentity", "true");
        String millis = String.valueOf(timeout.toMillis());
        props.put(p + ".connectiontimeout", millis);
        props.put(p + ".timeout", millis);
        props.put(p + ".writetimeout", millis);
        props.put("mail.debug", String.valueOf(debug));
        return mail;
    }
}
