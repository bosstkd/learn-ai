package com.learnai.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.learnai.support.MimeBodies;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

/**
 * Story #152 : emails HTML aux couleurs de la charte v2. Vérifie, pour CHAQUE modèle en français ET en anglais :
 * aucun « var(-- » ni feuille de style (styles inline seulement), couleurs = jetons du thème CLAIR du fichier
 * partagé, en-tête v2 (dégradé de l'en-tête + marque), contraste AA (>= 4,5:1) de chaque texte sur le fond réellement
 * peint derrière lui (et sur chaque extrémité d'un dégradé).
 */
class EmailHtmlTest {

    private static final EmailTemplates TEMPLATES = EmailTemplates.standalone();
    private static final DesignTokens TOKENS = DesignTokens.load();
    private static final double AA_TEXT = 4.5;

    /** Tous les emails envoyés aux apprenants, rendus dans la langue demandée. */
    static Map<String, String> allEmails(String language) {
        EmailContext ctx = EmailContext.of(language, "Europe/Paris", Instant.parse("2026-12-12T10:00:00Z"));
        String q = "lang=" + language;
        Map<String, EmailTemplates.RenderedEmail> rendered = new LinkedHashMap<>();
        rendered.put("verification", TEMPLATES.verification(
                "https://learn.example.org/verify-email?token=AbCdEfGhIjKlMnOpQrStUvWx&" + q, Duration.ofDays(1), ctx));
        rendered.put("passwordReset", TEMPLATES.passwordReset(
                "https://learn.example.org/reset-password?token=ZyXwVuTsRqPoNmLkJiHg&" + q, Duration.ofHours(1), ctx));
        rendered.put("accountExists", TEMPLATES.accountExists("https://learn.example.org/?" + q, ctx));
        rendered.put("reviewReminder", TEMPLATES.reviewReminder("https://learn.example.org/reviews?" + q,
                "https://learn.example.org/unsubscribe?token=u.s&" + q,
                "https://learn.example.org/courses/python-basics?section=2&" + q, 7, 3, ctx));
        rendered.put("dailyReminder", TEMPLATES.reviewReminder("https://learn.example.org/reviews?" + q,
                "https://learn.example.org/unsubscribe?token=u.s&" + q,
                "https://learn.example.org/courses/python-basics?" + q, 0, 0, ctx));
        Map<String, String> html = new LinkedHashMap<>();
        rendered.forEach((name, email) -> html.put(name, TEMPLATES.html(email, ctx)));
        return html;
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "fr"})
    void theHtmlUsesOnlyInlineStylesResolvedFromTheLightThemeOfTheSharedTokens(String language) {
        Set<String> light = Set.copyOf(TOKENS.theme("light").values());
        for (Map.Entry<String, String> email : allEmails(language).entrySet()) {
            String html = email.getValue();
            // story #159 : seule exception, la feuille de polices réservée à Outlook (commentaire conditionnel mso,
            // invisible des autres clients) et la classe des blocs de code qu'elle vise
            String outsideOutlook = EmailClients.withoutConditionalComments(html);
            assertThat(outsideOutlook).as(email.getKey()).doesNotContain("<style").doesNotContain("<!--");
            assertThat(html.replace("class=\"" + EmailHtml.MONO_CLASS + "\"", "")).doesNotContain("class=\"");
            assertThat(html).as(email.getKey()).doesNotContain("var(--").doesNotContain("var(")
                    .contains("<html lang=\"" + language + "\">")
                    .contains("<meta name=\"color-scheme\" content=\"light only\">")
                    .contains(">" + EmailHtml.BRAND + "</p>");
            Matcher hex = Pattern.compile("#[0-9a-fA-F]{6}\\b").matcher(html);
            while (hex.find()) {
                assertThat(light).as(email.getKey() + " colour " + hex.group()).contains(hex.group());
            }
            // en-tête v2 : dégradé de l'en-tête (jeton) + couleur de départ pour les clients sans dégradé
            assertThat(html).contains("background-image:" + TOKENS.value("light", "gradient-header").orElseThrow())
                    .contains("bgcolor=\"" + TOKENS.value("light", "gradient-header-start").orElseThrow() + "\"");
            // aucune couleur propre au thème sombre
            assertThat(html).doesNotContain(TOKENS.value("dark", "color-surface").orElseThrow())
                    .doesNotContain(TOKENS.value("dark", "color-background").orElseThrow());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "fr"})
    void everyTextOfEveryEmailHasAaContrastOnTheBackgroundPaintedBehindIt(String language) {
        for (Map.Entry<String, String> email : allEmails(language).entrySet()) {
            List<String> checked = new ArrayList<>();
            for (TextRun run : textRuns(email.getValue())) {
                assertThat(run.color()).as(email.getKey() + ": colour of « " + run.text() + " »").isNotNull();
                assertThat(run.backgrounds()).as(email.getKey() + ": background of « " + run.text() + " »")
                        .isNotEmpty();
                for (String background : run.backgrounds()) {
                    assertThat(contrast(run.color(), background))
                            .as("%s (%s): « %s » %s on %s", email.getKey(), language, run.text(), run.color(), background)
                            .isGreaterThanOrEqualTo(AA_TEXT);
                }
                checked.add(run.text());
            }
            assertThat(String.join(" ", checked)).as(email.getKey()).contains(EmailHtml.BRAND).contains("https://");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "fr"})
    void theHtmlKeepsTheTranslatedTextLinksAndCodeOfThePlainVersion(String language) {
        EmailContext ctx = EmailContext.of(language, null, null);
        EmailTemplates.RenderedEmail email = TEMPLATES.verification(
                "https://learn.example.org/verify-email?token=AbCdEfGhIjKlMnOpQrStUvWx&lang=" + language,
                Duration.ofDays(1), ctx);
        String html = TEMPLATES.html(email, ctx);
        assertThat(html).contains("href=\"https://learn.example.org/verify-email?token=AbCdEfGhIjKlMnOpQrStUvWx&amp;lang="
                + language + "\"")
                .contains(TOKENS.value("light", "font-family-mono").orElseThrow())
                .contains(">AbCdEfGhIjKlMnOpQrStUvWx</p>")
                .contains(language.equals("fr") ? "Bienvenue" : "Welcome")
                .contains(TEMPLATES.text("email.html.tagline", ctx))
                .contains(EmailHtml.escape(TEMPLATES.text("email.html.footer", ctx)));
        assertThat(TEMPLATES.text("email.html.tagline", EmailContext.of("fr", null, null)))
                .isNotEqualTo(TEMPLATES.text("email.html.tagline", EmailContext.of("en", null, null)));
    }

    @Test
    void textIsEscapedAndAnUnresolvedTokenIsRefused() {
        String html = EmailHtml.standard().render("en", "a <b>", "Hello <script>alert(1)</script> & bye", "t", "f");
        assertThat(html).doesNotContain("<script>").contains("&lt;script&gt;").contains("&amp; bye")
                .contains("<title>a &lt;b&gt;</title>");
        Map<String, String> unresolved = new HashMap<>(TOKENS.theme("light"));
        unresolved.put("color-text", "var(--color-neutral-800)");
        assertThatThrownBy(() -> new EmailHtml(DesignTokens.of(Map.of("light", unresolved))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("color-text");
        Map<String, String> missing = new HashMap<>(TOKENS.theme("light"));
        missing.remove("gradient-header");
        assertThatThrownBy(() -> new EmailHtml(DesignTokens.of(Map.of("light", missing))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("gradient-header");
    }

    @Test
    void theSmtpMailerSendsATextAndAnHtmlVersion() throws Exception {
        List<jakarta.mail.internet.MimeMessage> sent = new ArrayList<>();
        org.springframework.mail.javamail.JavaMailSenderImpl sender =
                new org.springframework.mail.javamail.JavaMailSenderImpl() {
                    @Override
                    public void send(jakarta.mail.internet.MimeMessage message) {
                        sent.add(message);
                    }
                };
        SmtpVerificationMailer mailer = new SmtpVerificationMailer(sender, "noreply@x.org", "learn AI",
                Duration.ofDays(1), Duration.ofHours(1), TEMPLATES);
        mailer.sendReviewReminder("ada@x.org", "https://x.org/reviews?lang=fr", "https://x.org/unsubscribe?token=u.s&lang=fr",
                null, 2, 1, EmailContext.of("fr", null, null));
        mailer.sendOperatorAlert("ops@x.org", "Mail queue stuck");
        assertThat(MimeBodies.plain(sent.get(0))).contains("https://x.org/reviews?lang=fr");
        assertThat(MimeBodies.html(sent.get(0)).orElseThrow()).contains("<html lang=\"fr\">")
                .contains("href=\"https://x.org/reviews?lang=fr\"").doesNotContain("var(--");
        // alerte à l'exploitant : texte seul
        assertThat(MimeBodies.html(sent.get(1))).isEmpty();
        assertThat(MimeBodies.plain(sent.get(1))).contains("Mail queue stuck");
    }

    /**
     * Story #158 (dette « thème non appliqué aux emails ») : CHAQUE email envoyé à un apprenant par le vrai mailer
     * SMTP (vérification, compte existant, réinitialisation, rappel de révision, rappel quotidien) part en
     * multipart texte + HTML, dans la langue du profil, avec l'en-tête aux couleurs de la charte (jetons du thème
     * clair du fichier partagé) ; jamais de texte brut seul.
     */
    @ParameterizedTest
    @ValueSource(strings = {"en", "fr"})
    void everyLearnerEmailSentBySmtpIsHtmlInTheCharterColours(String language) throws Exception {
        List<jakarta.mail.internet.MimeMessage> sent = new ArrayList<>();
        org.springframework.mail.javamail.JavaMailSenderImpl sender =
                new org.springframework.mail.javamail.JavaMailSenderImpl() {
                    @Override
                    public void send(jakarta.mail.internet.MimeMessage message) {
                        sent.add(message);
                    }
                };
        SmtpVerificationMailer mailer = new SmtpVerificationMailer(sender, "noreply@x.org", "learn AI",
                Duration.ofDays(1), Duration.ofHours(1), TEMPLATES);
        EmailContext ctx = EmailContext.of(language, "Europe/Paris", Instant.parse("2026-12-12T10:00:00Z"));
        mailer.sendVerification("ada@x.org", "https://x.org/verify-email?token=abc&lang=" + language, ctx);
        mailer.sendAccountExists("ada@x.org", "https://x.org/?lang=" + language, ctx);
        mailer.sendPasswordReset("ada@x.org", "https://x.org/reset-password?token=def&lang=" + language, ctx);
        mailer.sendReviewReminder("ada@x.org", "https://x.org/reviews?lang=" + language,
                "https://x.org/unsubscribe?token=u.s&lang=" + language, null, 4, 2, ctx);
        mailer.sendReviewReminder("ada@x.org", "https://x.org/reviews?lang=" + language,
                "https://x.org/unsubscribe?token=u.s&lang=" + language,
                "https://x.org/courses/python-basics?lang=" + language, 0, 0, ctx);
        assertThat(sent).hasSize(5);
        String headerStart = TOKENS.value("light", "gradient-header-start").orElseThrow().toLowerCase();
        String text = TOKENS.value("light", "color-text").orElseThrow().toLowerCase();
        for (jakarta.mail.internet.MimeMessage message : sent) {
            String subject = message.getSubject();
            String html = MimeBodies.html(message).orElseThrow(() -> new AssertionError("no HTML part: " + subject));
            assertThat(MimeBodies.plain(message)).as(subject).isNotBlank();
            assertThat(html).as(subject).contains("<html lang=\"" + language + "\">").doesNotContain("var(--");
            assertThat(html.toLowerCase()).as(subject).contains(headerStart).contains(text);
        }
    }

    // --- outils ------------------------------------------------------------------------------------------------

    record TextRun(String text, String color, List<String> backgrounds) {
    }

    private static final Pattern TAG = Pattern.compile("<(/?)([a-zA-Z0-9]+)([^>]*)>|([^<]+)");
    private static final Pattern STYLE = Pattern.compile("style=\"([^\"]*)\"");
    private static final Set<String> VOID = Set.of("meta", "br", "img", "hr", "input", "link");

    /** Textes du corps avec leur couleur et le(s) fond(s) peint(s) derrière (dégradé : chaque extrémité). */
    static List<TextRun> textRuns(String html) {
        List<TextRun> runs = new ArrayList<>();
        Deque<Map<String, String>> stack = new ArrayDeque<>();
        boolean inBody = false;
        // commentaires (dont conditionnels mso) ignorés : vue d'un client autre qu'Outlook, ou déjà dépliés
        Matcher m = TAG.matcher(EmailClients.withoutConditionalComments(html.substring(html.indexOf("<html"))));
        while (m.find()) {
            if (m.group(4) != null) {
                String text = m.group(4).strip();
                if (inBody && !text.isEmpty()) {
                    runs.add(run(text, stack));
                }
                continue;
            }
            String name = m.group(2).toLowerCase();
            if (name.equals("body")) {
                inBody = m.group(1).isEmpty();
            }
            if (!m.group(1).isEmpty()) {
                stack.pop();
            } else if (!VOID.contains(name) && !m.group(3).endsWith("/")) {
                stack.push(declarations(m.group(3)));
            }
        }
        return runs;
    }

    private static Map<String, String> declarations(String attributes) {
        Map<String, String> out = new HashMap<>();
        Matcher s = STYLE.matcher(attributes);
        if (s.find()) {
            for (String declaration : s.group(1).split(";")) {
                int colon = declaration.indexOf(':');
                if (colon > 0) {
                    out.put(declaration.substring(0, colon).strip(), declaration.substring(colon + 1).strip());
                }
            }
        }
        return out;
    }

    private static TextRun run(String text, Deque<Map<String, String>> stack) {
        String color = null;
        List<String> backgrounds = new ArrayList<>();
        for (Map<String, String> element : stack) { // du plus proche au plus lointain
            if (color == null && element.containsKey("color")) {
                color = element.get("color");
            }
            if (backgrounds.isEmpty() && element.containsKey("background-color")) {
                backgrounds.add(element.get("background-color"));
                String image = element.get("background-image");
                if (image != null) {
                    Matcher hex = Pattern.compile("#[0-9a-fA-F]{6}").matcher(image);
                    while (hex.find()) {
                        backgrounds.add(hex.group());
                    }
                }
            }
        }
        return new TextRun(text.length() > 60 ? text.substring(0, 60) : text, color, backgrounds);
    }

    static double contrast(String a, String b) {
        double la = luminance(a);
        double lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static double luminance(String hex) {
        int rgb = Integer.parseInt(hex.substring(1), 16);
        double[] c = {(rgb >> 16) & 0xff, (rgb >> 8) & 0xff, rgb & 0xff};
        for (int i = 0; i < 3; i++) {
            double v = c[i] / 255.0;
            c[i] = v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2];
    }
}
