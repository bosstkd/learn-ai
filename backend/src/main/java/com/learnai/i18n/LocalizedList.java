package com.learnai.i18n;

import java.util.List;

/**
 * Liste de textes par langue (story #128), pour les listes dont la LONGUEUR peut différer d'une langue à l'autre
 * (réponses acceptées d'une question à réponse courte) : {@code en} (référence) et {@code fr} (facultative ;
 * {@code null} ou vide = absente). Stockée {@code {en: [...], fr: [...]}} ; une ancienne liste est lue comme
 * {@code {en: [...]}}. {@link #toString()} = liste anglaise seule si pas de variante (empreintes inchangées).
 */
public record LocalizedList(List<String> en, List<String> fr) {

    public LocalizedList {
        en = en == null ? List.of() : List.copyOf(en);
        fr = fr == null || fr.isEmpty() ? null : List.copyOf(fr);
    }

    public static LocalizedList of(List<String> en) {
        return new LocalizedList(en, null);
    }

    public static LocalizedList empty() {
        return new LocalizedList(List.of(), null);
    }

    /** Variante de {@code language} ({@code null} si absente). */
    public List<String> get(ContentLanguage language) {
        List<String> value = language == ContentLanguage.FR ? fr : en;
        return value == null || value.isEmpty() ? null : value;
    }

    public LocalizedList withFr(List<String> value) {
        return new LocalizedList(en, value);
    }

    /** Toutes les variantes (anglais d'abord, sans doublon). */
    public List<String> all() {
        if (fr == null) {
            return en;
        }
        java.util.LinkedHashSet<String> all = new java.util.LinkedHashSet<>(en);
        all.addAll(fr);
        return List.copyOf(all);
    }

    @Override
    public String toString() {
        return fr == null ? String.valueOf(en) : en + "\u0001fr\u0001" + fr;
    }
}
