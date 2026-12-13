package com.learnai.mail;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import org.springframework.context.MessageSource;
import org.springframework.context.support.ResourceBundleMessageSource;

/**
 * Modèles d'emails BILINGUES (story #117) : textes dans {@code messages_en.properties} / {@code messages_fr.properties}
 * lus par le {@link MessageSource} de Spring ({@link #newMessageSource()}, bean {@code messageSource} de
 * {@link MailConfig}). Un modèle = clés {@code email.<nom>.subject} et {@code email.<nom>.body} ({@link #compose}) ;
 * dates écrites selon la langue et le fuseau du destinataire ({@link #dateTime}) ; durées traduites
 * ({@link #validity}). RÉUTILISABLE tel quel par les futurs rappels de révision (#32, #62) : ajouter leurs clés dans
 * les DEUX fichiers puis appeler {@code compose("reviewReminder", context, ...)}.
 */
public class EmailTemplates {

    /** Fichiers {@code messages_<langue>.properties} à la racine du classpath. */
    public static final String BASENAME = "messages";

    /** Email prêt à envoyer. */
    public record RenderedEmail(String subject, String body) {
    }

    private final MessageSource messages;

    public EmailTemplates(MessageSource messages) {
        this.messages = messages;
    }

    /** Modèles lus directement dans les fichiers (tests unitaires, classes statiques historiques). */
    public static EmailTemplates standalone() {
        return new EmailTemplates(newMessageSource());
    }

    /**
     * Source des messages : UTF-8, MessageFormat toujours appliqué (apostrophe = {@code ''}), jamais la langue du
     * système : une langue inconnue retombe sur l'ANGLAIS.
     */
    public static ResourceBundleMessageSource newMessageSource() {
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        source.setBasename(BASENAME);
        source.setDefaultEncoding("UTF-8");
        source.setFallbackToSystemLocale(false);
        source.setDefaultLocale(EmailContext.DEFAULT_LOCALE);
        source.setAlwaysUseMessageFormat(true);
        return source;
    }

    /**
     * Story #152 : version HTML (charte v2, thème clair, styles inline tirés de {@code design-tokens.json}) d'un
     * email rendu : même texte, en-tête de l'application, sous-titre et pied de page traduits.
     */
    public String html(RenderedEmail email, EmailContext context) {
        return html(email, context, EmailHtml.standard());
    }

    public String html(RenderedEmail email, EmailContext context, EmailHtml renderer) {
        return renderer.render(context.locale().getLanguage(), email.subject(), email.body(),
                text("email.html.tagline", context), text("email.html.footer", context));
    }

    /** Texte de la clé dans la langue du contexte. */
    public String text(String key, EmailContext context, Object... args) {
        return messages.getMessage(key, args, context.locale());
    }

    /** Sujet et corps du modèle {@code name}. */
    public RenderedEmail compose(String name, EmailContext context, Object... bodyArgs) {
        return new RenderedEmail(text("email." + name + ".subject", context),
                text("email." + name + ".body", context, bodyArgs));
    }

    /**
     * Date et heure selon la langue (motif {@code email.dateTime.pattern} du fichier de la langue) et le FUSEAU du
     * destinataire, fuseau précisé : « 8 décembre 2026 à 14:30 (Europe/Paris) ».
     */
    public String dateTime(Instant instant, EmailContext context) {
        DateTimeFormatter format = DateTimeFormatter.ofPattern(text("email.dateTime.pattern", context),
                context.locale()).withZone(context.zone());
        return format.format(instant) + " (" + context.zone().getId() + ")";
    }

    /** Durée de validité traduite (mêmes unités que {@link LinkValidity}). */
    public String validity(Duration validity, EmailContext context) {
        List<String> parts = new ArrayList<>();
        for (LinkValidity.Part part : LinkValidity.parts(validity)) {
            parts.add(text("email.duration." + part.unit(), context, part.count()));
        }
        return parts.size() == 1 ? parts.get(0) : text("email.duration.join", context, parts.get(0), parts.get(1));
    }

    /** « jusqu'au … » ajouté après la durée, vide sans date d'expiration. */
    private String until(EmailContext context) {
        return context.expiresAt() == null ? ""
                : " (" + text("email.until", context, dateTime(context.expiresAt(), context)) + ")";
    }

    private String codeParagraph(String link, String pageKey, EmailContext context) {
        return EmailCode.of(link).map(code -> text("email.code.paragraph", context, text(pageKey, context), code))
                .orElse("");
    }

    public RenderedEmail verification(String link, Duration validity, EmailContext context) {
        return compose("verification", context, link, codeParagraph(link, "email.code.verificationPage", context),
                validity(validity, context), until(context));
    }

    public RenderedEmail passwordReset(String link, Duration validity, EmailContext context) {
        return compose("passwordReset", context, link, codeParagraph(link, "email.code.resetPage", context),
                validity(validity, context), until(context));
    }

    /**
     * Story #32 : rappel de révision. {@code reviewsLink} = page de révision (langue du compte comprise) ; le lien
     * du profil (désactiver, changer l'heure) en est déduit avec la même langue.
     */
    public RenderedEmail reviewReminder(String reviewsLink, int dueCount, EmailContext context) {
        return reviewReminder(reviewsLink, null, dueCount, context);
    }

    /**
     * Story #146 : avec le lien de désinscription en un clic ({@code {3}} du texte) ; null (rappel mis en file
     * avant #146) = lien du profil à la place.
     */
    public RenderedEmail reviewReminder(String reviewsLink, String unsubscribeLink, int dueCount,
                                        EmailContext context) {
        return reviewReminder(reviewsLink, unsubscribeLink, null, dueCount, context);
    }

    /**
     * Story #147 : avec la leçon en cours à reprendre ({@code {4}} du texte = paragraphe
     * {@code email.reviewReminder.resume}) ; null = aucun paragraphe.
     */
    public RenderedEmail reviewReminder(String reviewsLink, String unsubscribeLink, String courseLink, int dueCount,
                                        EmailContext context) {
        return reviewReminder(reviewsLink, unsubscribeLink, courseLink, dueCount, 0, context);
    }

    /**
     * Story #62 : rappel QUOTIDIEN. {@code streak} > 0 => paragraphe {@code email.reminder.streak} (série à
     * prolonger aujourd'hui) en tête. {@code dueCount} = 0 => texte {@code email.dailyReminder.*} : rien à réviser,
     * la leçon {@code courseLink} est proposée (page de révision à défaut).
     */
    public RenderedEmail reviewReminder(String reviewsLink, String unsubscribeLink, String courseLink, int dueCount,
                                        int streak, EmailContext context) {
        String[] links = reviewReminderLinks(reviewsLink);
        String unsubscribe = unsubscribeLink == null ? links[1] : unsubscribeLink;
        String streakParagraph = streak > 0 ? text("email.reminder.streak", context, streak) : "";
        if (dueCount <= 0) {
            return new RenderedEmail(text("email.dailyReminder.subject", context, streak),
                    text("email.dailyReminder.body", context, streakParagraph,
                            courseLink == null ? links[0] : courseLink, links[1], unsubscribe));
        }
        String resume = courseLink == null ? "" : text("email.reviewReminder.resume", context, courseLink);
        return new RenderedEmail(text("email.reviewReminder.subject", context, dueCount),
                text("email.reviewReminder.body", context, dueCount, links[0], links[1], unsubscribe, resume,
                        streakParagraph));
    }

    /**
     * Liens d'un rappel : page de révision (telle quelle) et page du profil, recomposée à partir de la base du lien
     * de révision ({@code <base>reviews?…}), langue reportée. Pur.
     */
    public static String[] reviewReminderLinks(String reviewsLink) {
        String url = reviewsLink == null ? "/" : reviewsLink;
        int q = url.indexOf('?');
        String path = q >= 0 ? url.substring(0, q) : url;
        String query = q >= 0 ? url.substring(q + 1) : "";
        String base = path.endsWith("reviews") ? path.substring(0, path.length() - "reviews".length()) : path;
        base = base.endsWith("/") ? base : base + "/";
        String language = null;
        for (String pair : query.split("&")) {
            if (pair.startsWith(EmailLinks.LANGUAGE_PARAM + "=")) {
                language = EmailLinks.language(pair.substring(EmailLinks.LANGUAGE_PARAM.length() + 1));
            }
        }
        return new String[] {url, EmailLinks.of(base, "profile", java.util.Map.of(), language)};
    }

    /**
     * @param appUrl adresse publique (se termine par « / ») ; un ancien lien de connexion ({@code .../login}, email
     *               mis en file avant l'ajout de la réinitialisation) est accepté
     */
    public RenderedEmail accountExists(String appUrl, EmailContext context) {
        String[] links = accountExistsLinks(appUrl);
        return compose("accountExists", context, links[0], links[1]);
    }

    /**
     * Story #140 : liens de connexion et « mot de passe oublié » recomposés à partir du lien d'accueil porté par
     * l'email ; sa langue ({@code ?lang=fr|en}, {@link EmailLinks}) est reportée sur les deux. Ancien lien
     * {@code .../login} ou adresse sans langue acceptés (liens sans langue). Pur.
     */
    public static String[] accountExistsLinks(String appUrl) {
        String url = appUrl == null ? "/" : appUrl;
        String query = "";
        int q = url.indexOf('?');
        if (q >= 0) {
            query = url.substring(q + 1);
            url = url.substring(0, q);
        }
        String base = url.endsWith("login") ? url.substring(0, url.length() - "login".length()) : url;
        base = base.endsWith("/") ? base : base + "/";
        String language = null;
        for (String pair : query.split("&")) {
            if (pair.startsWith(EmailLinks.LANGUAGE_PARAM + "=")) {
                language = EmailLinks.language(pair.substring(EmailLinks.LANGUAGE_PARAM.length() + 1));
            }
        }
        return new String[] {
                EmailLinks.of(base, "login", java.util.Map.of(), language),
                EmailLinks.of(base, "forgot-password", java.util.Map.of(), language)};
    }
}
