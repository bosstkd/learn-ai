package com.learnai.i18n;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Langues du CONTENU pédagogique (story #128). L'anglais est la langue de référence : toute donnée livrée l'a ;
 * le français est une variante facultative, servie quand elle existe.
 */
public enum ContentLanguage {
    EN("en"),
    FR("fr");

    private final String code;

    ContentLanguage(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    /** Langue de code {@code value} (« fr », « FR », « fr-CA »…), vide si non prise en charge. */
    public static Optional<ContentLanguage> parse(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        String primary = value.trim().toLowerCase(Locale.ROOT).split("[-_]", 2)[0];
        for (ContentLanguage language : values()) {
            if (language.code.equals(primary)) {
                return Optional.of(language);
            }
        }
        return Optional.empty();
    }

    /**
     * Première langue prise en charge d'un en-tête {@code Accept-Language} (poids {@code q} respectés, {@code q=0}
     * exclu, {@code *} ignoré) ; vide si aucune, ou en-tête absent/invalide (pur).
     */
    public static Optional<ContentLanguage> fromAcceptLanguage(String header) {
        if (header == null || header.isBlank()) {
            return Optional.empty();
        }
        List<Locale.LanguageRange> ranges;
        try {
            ranges = Locale.LanguageRange.parse(header);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        for (Locale.LanguageRange range : ranges) {
            if (range.getWeight() <= 0 || "*".equals(range.getRange())) {
                continue;
            }
            Optional<ContentLanguage> language = parse(range.getRange());
            if (language.isPresent()) {
                return language;
            }
        }
        return Optional.empty();
    }

    /**
     * Ordre de résolution de la story #128 (pur) : langue du COMPTE (story #116), puis {@code Accept-Language},
     * puis {@link #EN}.
     */
    public static ContentLanguage resolve(String accountLocale, String acceptLanguage) {
        return resolve(null, accountLocale, acceptLanguage);
    }

    /**
     * Story #129 (pur) : langue EXPLICITE de l'interface (en-tête {@link #HEADER}, envoyé par le front à chaque
     * requête = langue affichée) d'abord, puis l'ordre de la story #128. Valeur explicite non prise en charge =
     * ignorée.
     */
    public static ContentLanguage resolve(String explicit, String accountLocale, String acceptLanguage) {
        return parse(explicit).or(() -> parse(accountLocale)).or(() -> fromAcceptLanguage(acceptLanguage))
                .orElse(EN);
    }

    /** En-tête de la langue affichée par l'interface (story #129). */
    public static final String HEADER = "X-Content-Language";
}
