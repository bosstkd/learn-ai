package com.learnai.i18n;

/**
 * Texte de CONTENU pédagogique en plusieurs langues (story #128) : {@code en} (référence, toujours présent pour un
 * contenu livré) et {@code fr} (variante facultative ; {@code null} ou blanc = absente). Stocké en base sous la forme
 * {@code {en, fr}} ; une ancienne chaîne est lue comme {@code {en}} ({@link LocalizedTextConversions}) puis
 * convertie par la migration {@code 014-localized-content}.
 * Ne s'applique qu'aux TEXTES : identifiants, options (identifiants), bonnes réponses et code restent uniques.
 * {@link #toString()} = {@link #canonical()} : un texte sans variante française donne EXACTEMENT l'ancienne chaîne,
 * d'où des empreintes de contenu inchangées après la migration (pas de fausse fusion à trois voies).
 */
public record LocalizedText(String en, String fr) {

    public LocalizedText {
        fr = fr == null || fr.isBlank() ? null : fr;
    }

    /** Texte anglais seul ({@code null} si {@code en} est {@code null}). */
    public static LocalizedText of(String en) {
        return en == null ? null : new LocalizedText(en, null);
    }

    public static LocalizedText of(String en, String fr) {
        return en == null && fr == null ? null : new LocalizedText(en, fr);
    }

    /** Anglais de {@code text}, {@code null} si absent. */
    public static String englishOf(LocalizedText text) {
        return text == null ? null : text.en();
    }

    /**
     * Valeur BRUTE lue en base (document non converti) : chaîne = ancien format {@code {en}}, document
     * {@code {en, fr}} = nouveau format ; {@code null} sinon.
     */
    public static LocalizedText stored(Object raw) {
        if (raw instanceof String text) {
            return of(text);
        }
        if (raw instanceof java.util.Map<?, ?> map) {
            Object en = map.get("en");
            Object fr = map.get("fr");
            return of(en instanceof String e ? e : null, fr instanceof String f ? f : null);
        }
        return null;
    }

    /** Variante de {@code language}, {@code null} si absente. */
    public String get(ContentLanguage language) {
        String value = language == ContentLanguage.FR ? fr : en;
        return value == null || value.isBlank() ? null : value;
    }

    public boolean has(ContentLanguage language) {
        return get(language) != null;
    }

    /** Même texte avec la variante française {@code value}. */
    public LocalizedText withFr(String value) {
        return new LocalizedText(en, value);
    }

    /**
     * Texte servi en {@code language} : la variante demandée, sinon l'anglais (repli), sinon l'autre variante ;
     * jamais {@code null} (chaîne vide seulement si le texte n'a aucune variante).
     */
    public Resolved resolve(ContentLanguage language) {
        String wanted = get(language);
        if (wanted != null) {
            return new Resolved(wanted, language, false);
        }
        if (en != null && !en.isBlank()) {
            return new Resolved(en, ContentLanguage.EN, true);
        }
        String other = get(language == ContentLanguage.FR ? ContentLanguage.EN : ContentLanguage.FR);
        return other == null ? new Resolved("", ContentLanguage.EN, true)
                : new Resolved(other, language == ContentLanguage.FR ? ContentLanguage.EN : ContentLanguage.FR, true);
    }

    /** Forme canonique (empreintes) : l'anglais seul s'il n'y a pas de variante française. */
    public String canonical() {
        return fr == null ? String.valueOf(en) : en + "\u0001fr\u0001" + fr;
    }

    @Override
    public String toString() {
        return canonical();
    }

    /** Valeur servie, langue effectivement servie, et repli ({@code true} : la langue demandée manquait). */
    public record Resolved(String text, ContentLanguage language, boolean fallback) {
    }
}
