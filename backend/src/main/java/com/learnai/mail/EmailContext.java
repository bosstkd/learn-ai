package com.learnai.mail;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Set;

/**
 * Destinataire d'un email (story #117) : langue ({@code fr}/{@code en} du profil, ANGLAIS si absente ou inconnue),
 * fuseau de l'apprenant (dates écrites dans ce fuseau, story #94) et date d'expiration du lien ({@code null} = pas de
 * date écrite). Fixés au moment de la mise en file (langue du profil au moment de l'envoi demandé).
 */
public record EmailContext(Locale locale, ZoneId zone, Instant expiresAt) {

    /** Langues des emails (= langues de l'interface, {@code user.UserLocales.SUPPORTED}, vérifié par les tests). */
    public static final Set<String> LANGUAGES = Set.of("fr", "en");
    /** Langue d'un email dont le destinataire n'a pas choisi de langue. */
    public static final Locale DEFAULT_LOCALE = Locale.ENGLISH;
    /** Anglais, UTC, sans date (anciens appels, emails déjà en file avant la story #117). */
    public static final EmailContext ENGLISH = new EmailContext(DEFAULT_LOCALE, ZoneOffset.UTC, null);

    public EmailContext {
        locale = locale == null || !LANGUAGES.contains(locale.getLanguage()) ? DEFAULT_LOCALE
                : Locale.forLanguageTag(locale.getLanguage());
        zone = zone == null ? ZoneOffset.UTC : zone;
    }

    /** Depuis les valeurs stockées (langue du profil, identifiant de fuseau) ; valeurs invalides => défauts. Pur. */
    public static EmailContext of(String language, String timeZone, Instant expiresAt) {
        Locale locale = language == null ? null : Locale.forLanguageTag(language);
        ZoneId zone = null;
        if (timeZone != null) {
            try {
                zone = ZoneId.of(timeZone);
            } catch (DateTimeException e) {
                zone = null;
            }
        }
        return new EmailContext(locale, zone, expiresAt);
    }

    /** {@code fr} ou {@code en}. */
    public String language() {
        return locale.getLanguage();
    }
}
