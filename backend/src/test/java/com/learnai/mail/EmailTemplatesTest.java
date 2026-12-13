package com.learnai.mail;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.user.UserLocales;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.Locale;
import java.util.Properties;
import org.junit.jupiter.api.Test;

/** Story #117 : emails d'inscription et de vérification rédigés via MessageSource, dans la langue du profil. */
class EmailTemplatesTest {

    private static final EmailTemplates TEMPLATES = EmailTemplates.standalone();
    private static final String LINK = "https://x.org/verify-email?token=abc123";
    private static final Instant EXPIRES = Instant.parse("2026-12-08T13:30:00Z");
    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");

    @Test
    void theVerificationEmailIsWrittenInFrench() {
        EmailContext french = EmailContext.of("fr", "Europe/Paris", EXPIRES);
        EmailTemplates.RenderedEmail email = TEMPLATES.verification(LINK, Duration.ofDays(1), french);

        assertThat(email.subject()).isEqualTo("Confirmez votre adresse e-mail - learn AI");
        assertThat(email.body()).startsWith("Bienvenue sur learn AI !").contains(LINK)
                .contains("collez ce code :\n\nabc123\n")
                .contains("n'est utilisable qu'une fois et expire dans 24 heures (le 8 décembre 2026 à 14:30 "
                        + "(Europe/Paris)).")
                .doesNotContain("''").doesNotContain("{").doesNotContain("Welcome");
    }

    @Test
    void theVerificationEmailIsWrittenInEnglish() {
        EmailContext english = EmailContext.of("en", "America/New_York", EXPIRES);
        EmailTemplates.RenderedEmail email = TEMPLATES.verification(LINK, Duration.ofHours(48), english);

        assertThat(email.subject()).isEqualTo("Confirm your email address - learn AI");
        assertThat(email.body()).startsWith("Welcome to learn AI!").contains(LINK)
                .contains("paste this code:\n\nabc123\n")
                .contains("expires in 2 days (on December 8, 2026 at 8:30 AM (America/New_York)).").doesNotContain("''");
    }

    @Test
    void withoutLocaleTheEmailIsInEnglish() {
        EmailTemplates.RenderedEmail none = TEMPLATES.verification(LINK, Duration.ofDays(1),
                EmailContext.of(null, null, null));
        assertThat(none.subject()).isEqualTo(VerificationEmail.SUBJECT);
        assertThat(none.body()).isEqualTo(VerificationEmail.body(LINK));
        // Langue inconnue du profil (donnée ancienne ou altérée) : anglais aussi.
        assertThat(TEMPLATES.verification(LINK, Duration.ofDays(1), EmailContext.of("de", null, null)).subject())
                .isEqualTo(VerificationEmail.SUBJECT);
        // Email mis en file avant la story : ni langue ni fuseau.
        assertThat(new OutgoingEmail(EmailKind.VERIFICATION, "a@b.c", LINK, EXPIRES).context().locale())
                .isEqualTo(Locale.ENGLISH);
    }

    @Test
    void datesFollowTheLanguageAndTheTimeZoneOfTheLearner() {
        assertThat(TEMPLATES.dateTime(EXPIRES, EmailContext.of("fr", "Europe/Paris", null)))
                .isEqualTo("8 décembre 2026 à 14:30 (Europe/Paris)");
        assertThat(TEMPLATES.dateTime(EXPIRES, EmailContext.of("fr", "Asia/Tokyo", null)))
                .startsWith("8 décembre 2026 à 22:30");
        assertThat(TEMPLATES.dateTime(EXPIRES, EmailContext.of("en", "UTC", null)))
                .isEqualTo("December 8, 2026 at 1:30 PM (UTC)");
        assertThat(EmailContext.of("fr", "Not/AZone", null).zone()).isEqualTo(ZoneId.of("Z"));
        assertThat(EmailContext.of("fr", "Europe/Paris", null).zone()).isEqualTo(PARIS);
    }

    @Test
    void durationsAreTranslated() {
        EmailContext fr = EmailContext.of("fr", null, null);
        assertThat(TEMPLATES.validity(Duration.ofDays(1), fr)).isEqualTo("24 heures");
        assertThat(TEMPLATES.validity(Duration.ofHours(1), fr)).isEqualTo("1 heure");
        assertThat(TEMPLATES.validity(Duration.ofMinutes(90), fr)).isEqualTo("1 heure 30 minutes");
        assertThat(TEMPLATES.validity(Duration.ofDays(7), fr)).isEqualTo("7 jours");
        assertThat(TEMPLATES.validity(Duration.ofMinutes(90), EmailContext.ENGLISH))
                .isEqualTo(LinkValidity.describe(Duration.ofMinutes(90)));
    }

    @Test
    void theAccountExistsNoticeCarriesTheLanguageOfItsHomeLinkToBothLinks() {
        EmailContext fr = EmailContext.of("fr", "Europe/Paris", null);
        String body = TEMPLATES.accountExists("https://x.org/app/?lang=fr", fr).body();
        assertThat(body).contains("https://x.org/app/login?lang=fr\n")
                .contains("https://x.org/app/forgot-password?lang=fr\n");
        assertThat(EmailTemplates.accountExistsLinks("https://x.org/?lang=en"))
                .containsExactly("https://x.org/login?lang=en", "https://x.org/forgot-password?lang=en");
        // sans langue, ancien lien « /login », langue inconnue : aucun paramètre
        assertThat(EmailTemplates.accountExistsLinks("https://x.org/"))
                .containsExactly("https://x.org/login", "https://x.org/forgot-password");
        assertThat(EmailTemplates.accountExistsLinks("https://x.org/login"))
                .containsExactly("https://x.org/login", "https://x.org/forgot-password");
        assertThat(EmailTemplates.accountExistsLinks("https://x.org/?lang=de"))
                .containsExactly("https://x.org/login", "https://x.org/forgot-password");
    }

    @Test
    void theAccountExistsNoticeAndThePasswordResetAreBilingual() {
        EmailContext fr = EmailContext.of("fr", "Europe/Paris", null);
        EmailTemplates.RenderedEmail notice = TEMPLATES.accountExists("https://x.org/", fr);
        assertThat(notice.subject()).isEqualTo("Vous avez déjà un compte learn AI");
        assertThat(notice.body()).contains("https://x.org/login").contains("https://x.org/forgot-password")
                .contains("un compte existe déjà");
        assertThat(TEMPLATES.accountExists("https://x.org/", EmailContext.ENGLISH).body())
                .isEqualTo(AccountExistsEmail.body("https://x.org/"));

        EmailTemplates.RenderedEmail reset = TEMPLATES.passwordReset("https://x.org/reset-password?token=r",
                Duration.ofHours(1), fr);
        assertThat(reset.subject()).isEqualTo("Réinitialisez votre mot de passe - learn AI");
        assertThat(reset.body()).contains("expire dans 1 heure").contains("collez ce code :\n\nr\n");
    }

    @Test
    void bothMessageFilesDeclareTheSameKeysAndTheSameLanguagesAsTheInterface() throws IOException {
        assertThat(load("en").stringPropertyNames()).isEqualTo(load("fr").stringPropertyNames());
        assertThat(EmailContext.LANGUAGES).isEqualTo(new HashSet<>(UserLocales.SUPPORTED));
    }

    private static Properties load(String language) throws IOException {
        Properties properties = new Properties();
        try (InputStream in = EmailTemplatesTest.class.getResourceAsStream("/messages_" + language + ".properties")) {
            properties.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        return properties;
    }

    @Test
    void theReviewReminderIsWrittenInTheLanguageOfTheAccountWithAPluralAndAProfileLink() {
        String link = EmailLinks.reviews("https://x.org/app/", null, "fr");
        assertThat(link).isEqualTo("https://x.org/app/reviews?lang=fr");
        EmailTemplates.RenderedEmail french = TEMPLATES.reviewReminder(link, 12,
                EmailContext.of("fr", "Europe/Paris", null));
        assertThat(french.subject()).isEqualTo("12 flashcards à réviser aujourd'hui - learn AI");
        assertThat(french.body()).contains("12 flashcards sont à réviser aujourd'hui.")
                .contains(link).contains("https://x.org/app/profile?lang=fr")
                .contains("au plus un rappel par jour").doesNotContain("''").doesNotContain("{");

        EmailTemplates.RenderedEmail english = TEMPLATES.reviewReminder("https://x.org/reviews", 1,
                EmailContext.of("en", null, null));
        assertThat(english.subject()).isEqualTo("1 flashcard to review today - learn AI");
        assertThat(english.body()).contains("1 flashcard is due for review today.")
                .contains("https://x.org/reviews\n").contains("https://x.org/profile\n")
                .contains("at most one reminder a day");
        assertThat(TEMPLATES.reviewReminder("https://x.org/reviews", 1500, EmailContext.of(null, null, null))
                .subject()).isEqualTo("1,500 flashcards to review today - learn AI");
    }

    @Test
    void theReviewReminderLinksKeepTheLanguageOfTheAccount() {
        assertThat(EmailTemplates.reviewReminderLinks("https://x.org/test/learn-ai/reviews?lang=en"))
                .containsExactly("https://x.org/test/learn-ai/reviews?lang=en",
                        "https://x.org/test/learn-ai/profile?lang=en");
        assertThat(EmailTemplates.reviewReminderLinks("https://x.org/reviews"))
                .containsExactly("https://x.org/reviews", "https://x.org/profile");
    }

    @Test
    void storyOneFortySixTheReviewReminderOffersAOneClickUnsubscribeLink() {
        String unsubscribe = EmailLinks.unsubscribe("https://x.org/app/", "uid.sig", "fr");
        assertThat(unsubscribe).isEqualTo("https://x.org/app/unsubscribe?token=uid.sig&lang=fr");
        EmailTemplates.RenderedEmail french = TEMPLATES.reviewReminder("https://x.org/app/reviews?lang=fr",
                unsubscribe, 3, EmailContext.of("fr", "Europe/Paris", null));
        assertThat(french.body()).contains("en un clic, sans vous connecter :\n\n" + unsubscribe + "\n")
                .contains("https://x.org/app/profile?lang=fr").contains("quiz de fin de section ou examen")
                .doesNotContain("{");
        EmailTemplates.RenderedEmail english = TEMPLATES.reviewReminder("https://x.org/reviews",
                "https://x.org/unsubscribe?token=a.b", 3, EmailContext.of("en", null, null));
        assertThat(english.body()).contains("in one click, without signing in:\n\nhttps://x.org/unsubscribe?token=a.b\n")
                .contains("end-of-section quiz or exam");
        // Rappel mis en file avant la désinscription en un clic : lien du profil.
        assertThat(TEMPLATES.reviewReminder("https://x.org/reviews", null, 3, EmailContext.of("en", null, null))
                .body()).contains("without signing in:\n\nhttps://x.org/profile\n");
    }

    @Test
    void storyOneFortySixTheListUnsubscribeAddressIsTheApiBehindTheSamePage() {
        assertThat(EmailLinks.oneClickUnsubscribe("https://x.org/test/learn-ai/unsubscribe?token=u.s&lang=en"))
                .isEqualTo("https://x.org/test/learn-ai/api/reminders/unsubscribe?token=u.s&lang=en");
        assertThat(EmailLinks.oneClickUnsubscribe("https://x.org/unsubscribe?token=u.s"))
                .isEqualTo("https://x.org/api/reminders/unsubscribe?token=u.s");
        assertThat(EmailLinks.oneClickUnsubscribe(null)).isNull();
        assertThat(EmailLinks.oneClickUnsubscribe("https://x.org/profile")).isNull();
    }

    @Test
    void storyOneFortySixTheSmtpReminderCarriesTheOneClickHeaders() throws Exception {
        java.util.List<jakarta.mail.internet.MimeMessage> sent = new java.util.ArrayList<>();
        org.springframework.mail.javamail.JavaMailSenderImpl sender =
                new org.springframework.mail.javamail.JavaMailSenderImpl() {
                    @Override
                    public void send(jakarta.mail.internet.MimeMessage message) {
                        sent.add(message);
                    }
                };
        SmtpVerificationMailer mailer = new SmtpVerificationMailer(sender, "noreply@x.org", "learn AI",
                java.time.Duration.ofDays(1), java.time.Duration.ofHours(1), TEMPLATES);
        mailer.sendReviewReminder("ada@x.org", "https://x.org/reviews?lang=fr",
                "https://x.org/unsubscribe?token=u.s&lang=fr", 2, EmailContext.of("fr", null, null));
        assertThat(sent).hasSize(1);
        assertThat(sent.get(0).getHeader("List-Unsubscribe", null))
                .isEqualTo("<https://x.org/api/reminders/unsubscribe?token=u.s&lang=fr>");
        assertThat(sent.get(0).getHeader("List-Unsubscribe-Post", null)).isEqualTo("List-Unsubscribe=One-Click");
        assertThat(com.learnai.support.MimeBodies.plain(sent.get(0))).contains("https://x.org/unsubscribe?token=u.s&lang=fr");

        mailer.sendReviewReminder("ada@x.org", "https://x.org/reviews", 2, EmailContext.of("en", null, null));
        assertThat(sent.get(1).getHeader("List-Unsubscribe")).isNull();
    }

    @Test
    void storyOneFortySevenTheReviewReminderOffersToResumeTheLessonInProgress() throws Exception {
        String lesson = EmailLinks.course("https://x.org/app/", "python-basics", 3, "fr");
        assertThat(lesson).isEqualTo("https://x.org/app/courses/python-basics?section=3&lang=fr");
        EmailTemplates.RenderedEmail french = TEMPLATES.reviewReminder("https://x.org/app/reviews?lang=fr",
                "https://x.org/app/unsubscribe?token=u.s&lang=fr", lesson, 3, EmailContext.of("fr", null, null));
        assertThat(french.body()).contains("Votre leçon en cours vous attend aussi, là où vous l'avez laissée :\n\n"
                + lesson + "\n\nVous recevez").doesNotContain("{");
        EmailTemplates.RenderedEmail english = TEMPLATES.reviewReminder("https://x.org/reviews",
                "https://x.org/unsubscribe?token=a.b", "https://x.org/courses/ml?section=1", 3,
                EmailContext.of("en", null, null));
        assertThat(english.body()).contains("right where you left off:\n\nhttps://x.org/courses/ml?section=1\n\n"
                + "You receive");
        // Sans leçon en cours : pas de paragraphe, texte identique à l'ancien.
        assertThat(TEMPLATES.reviewReminder("https://x.org/reviews", "https://x.org/unsubscribe?token=a.b", null, 3,
                EmailContext.of("en", null, null)).body())
                .isEqualTo(TEMPLATES.reviewReminder("https://x.org/reviews", "https://x.org/unsubscribe?token=a.b", 3,
                        EmailContext.of("en", null, null)).body())
                .doesNotContain("lesson in progress").contains("https://x.org/reviews\n\nYou receive");

        // L'envoi SMTP écrit le lien de la leçon.
        java.util.List<jakarta.mail.internet.MimeMessage> sent = new java.util.ArrayList<>();
        org.springframework.mail.javamail.JavaMailSenderImpl sender =
                new org.springframework.mail.javamail.JavaMailSenderImpl() {
                    @Override
                    public void send(jakarta.mail.internet.MimeMessage message) {
                        sent.add(message);
                    }
                };
        SmtpVerificationMailer mailer = new SmtpVerificationMailer(sender, "noreply@x.org", "learn AI",
                java.time.Duration.ofDays(1), java.time.Duration.ofHours(1), TEMPLATES);
        mailer.sendReviewReminder("ada@x.org", "https://x.org/app/reviews?lang=fr", null, lesson, 2,
                EmailContext.of("fr", null, null));
        assertThat(com.learnai.support.MimeBodies.plain(sent.get(0))).contains(lesson);
    }

    @Test
    void storySixtyTwoTheDailyReminderTellsTheStreakAndOffersTheLessonWhenNothingIsDue() {
        String lesson = "https://x.org/app/courses/python-basics?lang=fr";
        EmailTemplates.RenderedEmail french = TEMPLATES.reviewReminder("https://x.org/app/reviews?lang=fr",
                "https://x.org/app/unsubscribe?token=a.b&lang=fr", lesson, 0, 4,
                EmailContext.of("fr", "Europe/Paris", null));
        assertThat(french.subject()).isEqualTo("Prolongez votre série de 4 jours - learn AI");
        assertThat(french.body()).contains("Vous avez appris 4 jours d'affilée")
                .contains("Reprenez votre leçon ici :\n\n" + lesson + "\n")
                .contains("ou terminé une section").contains("https://x.org/app/profile?lang=fr")
                .contains("https://x.org/app/unsubscribe?token=a.b&lang=fr").doesNotContain("{");

        EmailTemplates.RenderedEmail english = TEMPLATES.reviewReminder("https://x.org/reviews", null,
                "https://x.org/courses/ml", 0, 1, EmailContext.of("en", null, null));
        assertThat(english.subject()).isEqualTo("Keep your 1-day streak going - learn AI");
        assertThat(english.body()).contains("You have studied 1 day in a row")
                .contains("Pick up your lesson here:\n\nhttps://x.org/courses/ml\n")
                .contains("or finished a section");

        // Sans série : ni paragraphe, sujet neutre.
        EmailTemplates.RenderedEmail none = TEMPLATES.reviewReminder("https://x.org/reviews", null,
                "https://x.org/courses/ml", 0, 0, EmailContext.of("en", null, null));
        assertThat(none.subject()).isEqualTo("A few minutes of learning today - learn AI");
        assertThat(none.body()).doesNotContain("in a row").startsWith("Hello,\n\nYou have no flashcards");

        // Cartes dues : texte du rappel de révision, série en tête.
        EmailTemplates.RenderedEmail due = TEMPLATES.reviewReminder("https://x.org/reviews", null, null, 3, 2,
                EmailContext.of("en", null, null));
        assertThat(due.subject()).startsWith("3 flashcards");
        assertThat(due.body()).startsWith("Hello,\n\nYou have studied 2 days in a row")
                .contains("3 flashcards are due");
    }
}
