package com.learnai.i18n;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Langue du contenu de la requête en cours et RAPPORT de repli (story #128). Ouverte par l'intercepteur web
 * ({@code user.ContentLanguageInterceptor}) avec un fournisseur PARESSEUX de la langue (compte, puis
 * {@code Accept-Language}, puis anglais) : seules les requêtes qui servent du contenu la calculent. Hors requête
 * (seeders, tests unitaires) : anglais, rien n'est noté.
 * Chaque champ de contenu servi passe par {@link #text} : la valeur n'est jamais vide quand une variante existe et
 * tout repli est noté sous la clé du champ (ex. {@code course:python-basics.title}), puis ajouté à la réponse par
 * {@link LocalizationResponseAdvice} ({@code localization.fallbackFields}).
 */
public final class ContentLocale {

    private static final ThreadLocal<Context> CURRENT = new ThreadLocal<>();

    private ContentLocale() {
    }

    /** Ouvre le contexte de la requête (remplace un contexte resté ouvert). */
    public static void open(Supplier<ContentLanguage> language) {
        CURRENT.set(new Context(language));
    }

    /** Ouvre un contexte de langue fixe (tests, traitements). */
    public static void open(ContentLanguage language) {
        open(() -> language);
    }

    public static void close() {
        CURRENT.remove();
    }

    /** Langue demandée (anglais hors requête). */
    public static ContentLanguage language() {
        Context context = CURRENT.get();
        return context == null ? ContentLanguage.EN : context.language();
    }

    /** Texte servi pour le champ {@code field} (repli noté) ; {@code null} seulement si {@code text} est absent. */
    public static String text(String field, LocalizedText text) {
        if (text == null) {
            return null;
        }
        Context context = CURRENT.get();
        if (context == null) {
            return text.resolve(ContentLanguage.EN).text();
        }
        LocalizedText.Resolved resolved = text.resolve(context.language());
        context.note(field, resolved.fallback());
        return resolved.text();
    }

    /** Liste servie pour le champ {@code field} (repli noté si la variante demandée manque). */
    public static List<String> list(String field, LocalizedList list) {
        if (list == null) {
            return List.of();
        }
        ContentLanguage language = language();
        List<String> wanted = list.get(language);
        Context context = CURRENT.get();
        if (wanted != null) {
            if (context != null) {
                context.note(field, false);
            }
            return wanted;
        }
        if (list.en().isEmpty()) {
            return List.of();
        }
        if (context != null) {
            context.note(field, true);
        }
        return list.en();
    }

    /** Textes servis pour une liste de textes (une clé par élément : {@code field[i]}). */
    public static List<String> texts(String field, List<LocalizedText> texts) {
        if (texts == null) {
            return List.of();
        }
        List<String> served = new ArrayList<>(texts.size());
        for (int i = 0; i < texts.size(); i++) {
            String value = text(field + "[" + i + "]", texts.get(i));
            if (value != null) {
                served.add(value);
            }
        }
        return List.copyOf(served);
    }

    /** Rapport de la requête, vide si aucun champ de contenu n'a été servi. */
    public static Optional<Report> report() {
        Context context = CURRENT.get();
        return context == null || context.resolvedFields == 0 ? Optional.empty() : Optional.of(context.report());
    }

    /**
     * Rapport ajouté aux réponses : {@code language} = langue demandée, {@code fallback} = au moins un champ servi
     * en anglais faute de variante, {@code fallbackFields} = clés de ces champs (chacun porte ainsi son indicateur),
     * {@code fields} = nombre de champs de contenu servis.
     */
    public record Report(String language, boolean fallback, List<String> fallbackFields, int fields) {
    }

    private static final class Context {
        private final Supplier<ContentLanguage> supplier;
        private ContentLanguage language;
        private final Set<String> fallbacks = new LinkedHashSet<>();
        private int resolvedFields;

        Context(Supplier<ContentLanguage> supplier) {
            this.supplier = supplier;
        }

        ContentLanguage language() {
            if (language == null) {
                ContentLanguage value;
                try {
                    value = supplier.get();
                } catch (RuntimeException e) {
                    value = null; // jamais d'erreur à cause de la langue : anglais
                }
                language = value == null ? ContentLanguage.EN : value;
            }
            return language;
        }

        void note(String field, boolean fallback) {
            resolvedFields++;
            if (fallback) {
                fallbacks.add(field);
            }
        }

        Report report() {
            return new Report(language().code(), !fallbacks.isEmpty(), List.copyOf(fallbacks), resolvedFields);
        }
    }
}
