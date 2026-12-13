package com.learnai.mail;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.support.MimeBodies;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.MimeMessageHelper;

/**
 * Story #159 : APERÇUS des emails pour l'essai MANUEL dans de vrais clients de messagerie (procédure :
 * docs/06-recette-de-livraison.md). Écrit dans {@code backend/target/email-previews/} (ou {@code learnai.email.previews})
 * pour chaque modèle en français et en anglais : {@code <modèle>-<langue>.eml} (message multipart texte + HTML, tel
 * qu'envoyé, à ouvrir dans Outlook, Thunderbird, Apple Mail… ou à importer dans un service d'aperçu), le HTML seul,
 * et le HTML tel que chaque client SIMULÉ l'afficherait ({@link EmailClients}), plus un {@code README.txt}.
 */
class EmailPreviewsTest {

    static Path previewDirectory() {
        String configured = System.getProperty("learnai.email.previews");
        return configured != null && !configured.isBlank() ? Path.of(configured) : Path.of("target", "email-previews");
    }

    @Test
    void writesAMultipartMessageAndTheHtmlSeenByEachSimulatedClientForEveryEmail() throws Exception {
        Path dir = previewDirectory();
        Files.createDirectories(dir);
        EmailTemplates templates = EmailTemplates.standalone();
        List<String> written = new ArrayList<>();
        for (String language : List.of("en", "fr")) {
            EmailContext ctx = EmailContext.of(language, "Europe/Paris", Instant.parse("2026-12-12T10:00:00Z"));
            Map<String, String> html = EmailHtmlTest.allEmails(language);
            Map<String, EmailTemplates.RenderedEmail> plain = plainEmails(templates, ctx, language);
            for (Map.Entry<String, String> email : html.entrySet()) {
                String base = email.getKey() + "-" + language;
                EmailTemplates.RenderedEmail text = plain.get(email.getKey());
                Path eml = dir.resolve(base + ".eml");
                MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
                MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
                helper.setFrom("noreply@learn.example.org", "learn AI");
                helper.setTo("learner@example.org");
                helper.setSubject(text.subject());
                helper.setText(text.body(), email.getValue());
                message.saveChanges();
                try (OutputStream out = Files.newOutputStream(eml)) {
                    message.writeTo(out);
                }
                Files.writeString(dir.resolve(base + ".html"), email.getValue());
                for (EmailClients.Client client : EmailClients.ALL) {
                    Files.writeString(dir.resolve(base + "." + slug(client.name()) + ".html"),
                            EmailClients.render(client, email.getValue()));
                }
                written.add(base);
                // le message écrit se relit : texte ET HTML
                try (InputStream in = Files.newInputStream(eml)) {
                    MimeMessage read = new MimeMessage(Session.getInstance(new Properties()), in);
                    assertThat(read.getSubject()).isEqualTo(text.subject());
                    assertThat(MimeBodies.plain(read)).contains("https://learn.example.org/");
                    assertThat(MimeBodies.html(read).orElseThrow()).contains("<html lang=\"" + language + "\">");
                }
            }
        }
        StringBuilder readme = new StringBuilder("learn AI email previews (story #159)\n\n")
                .append("<email>-<lang>.eml : multipart message as sent (open it in each real mail client).\n")
                .append("<email>-<lang>.html : HTML part.\n")
                .append("<email>-<lang>.<client>.html : HTML as the simulated client would show it.\n")
                .append("Checklist : docs/06-recette-de-livraison.md\n\nClients simulated:\n");
        EmailClients.ALL.forEach(c -> readme.append("- ").append(slug(c.name())).append(" : ").append(c.name()).append('\n'));
        Files.writeString(dir.resolve("README.txt"), readme);
        assertThat(written).hasSize(10);
        assertThat(Files.list(dir).filter(p -> p.toString().endsWith(".eml")).count()).isGreaterThanOrEqualTo(10);
    }

    private static Map<String, EmailTemplates.RenderedEmail> plainEmails(EmailTemplates t, EmailContext ctx, String lang) {
        String q = "lang=" + lang;
        return Map.of(
                "verification", t.verification("https://learn.example.org/verify-email?token=AbCdEfGhIjKlMnOpQrStUvWx&" + q,
                        Duration.ofDays(1), ctx),
                "passwordReset", t.passwordReset("https://learn.example.org/reset-password?token=ZyXwVuTsRqPoNmLkJiHg&" + q,
                        Duration.ofHours(1), ctx),
                "accountExists", t.accountExists("https://learn.example.org/?" + q, ctx),
                "reviewReminder", t.reviewReminder("https://learn.example.org/reviews?" + q,
                        "https://learn.example.org/unsubscribe?token=u.s&" + q,
                        "https://learn.example.org/courses/python-basics?section=2&" + q, 7, 3, ctx),
                "dailyReminder", t.reviewReminder("https://learn.example.org/reviews?" + q,
                        "https://learn.example.org/unsubscribe?token=u.s&" + q,
                        "https://learn.example.org/courses/python-basics?" + q, 0, 0, ctx));
    }

    static String slug(String name) {
        String first = name.split("[ (]")[0].toLowerCase(Locale.ROOT);
        return name.startsWith("Clients without") ? "no-gradient" : name.startsWith("Apple") ? "apple-mail" : first;
    }
}
