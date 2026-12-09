package com.learnai.i18n;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * VALIDATEUR de cohérence entre l'anglais et une variante française (story #128, pur). Exécuté à l'import des
 * données de démarrage (fichiers {@code i18n/fr/...}) et à la publication d'un cours.
 * <ul>
 *   <li>REJET ({@link Report#errors}, message avec l'identifiant fautif) : nombre de questions ou de choix différent,
 *   identifiant inconnu ou absent, type différent, bonne réponse différente pour un même identifiant, réponses
 *   acceptées vides dans une langue fournie, nombre de sections/points différent ;</li>
 *   <li>SIGNALEMENT ({@link Report#missing}, jamais bloquant) : texte français absent (l'anglais sera servi).</li>
 * </ul>
 */
public final class TranslationConsistency {

    private TranslationConsistency() {
    }

    /**
     * Forme comparée d'une question (examen, rappel, positionnement) : identifiants, type, identifiants des choix,
     * bonne réponse, réponses acceptées (réponse courte) et textes par champ ({@code null}/blanc = absent).
     */
    public record QuestionShape(String id, String type, List<String> optionIds, String correctAnswer,
                                boolean shortAnswer, List<String> acceptedAnswers, Map<String, String> texts) {

        public QuestionShape {
            optionIds = optionIds == null ? List.of() : List.copyOf(optionIds);
            acceptedAnswers = acceptedAnswers == null ? List.of() : List.copyOf(acceptedAnswers);
            texts = texts == null ? Map.of() : java.util.Collections.unmodifiableMap(new LinkedHashMap<>(texts));
        }
    }

    /** Résultat : divergences (bloquantes) et textes français manquants (signalés). */
    public record Report(List<String> errors, List<String> missing) {

        public Report {
            errors = List.copyOf(errors);
            missing = List.copyOf(missing);
        }

        public static Report empty() {
            return new Report(List.of(), List.of());
        }

        public boolean consistent() {
            return errors.isEmpty();
        }

        public Report plus(Report other) {
            List<String> e = new ArrayList<>(errors);
            e.addAll(other.errors);
            List<String> m = new ArrayList<>(missing);
            m.addAll(other.missing);
            return new Report(e, m);
        }

        /** @throws TranslationMismatchException au moins une divergence (message = identifiants fautifs) */
        public Report requireConsistent() {
            if (!errors.isEmpty()) {
                throw new TranslationMismatchException(errors);
            }
            return this;
        }
    }

    /** Divergence entre langues : données refusées. */
    public static class TranslationMismatchException extends IllegalArgumentException {

        private final List<String> errors;

        public TranslationMismatchException(List<String> errors) {
            super("Inconsistent French translation: " + String.join("; ", errors));
            this.errors = List.copyOf(errors);
        }

        public List<String> errors() {
            return errors;
        }
    }

    /**
     * Compare les questions anglaises {@code en} et françaises {@code fr} d'un même ensemble {@code scope}
     * (ex. {@code exam:python-basics}). {@code fr} {@code null} = pas de variante : tout est « manquant ».
     */
    public static Report questions(String scope, List<QuestionShape> en, List<QuestionShape> fr) {
        List<String> errors = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        if (fr == null) {
            missing.add(scope);
            return new Report(errors, missing);
        }
        if (en.size() != fr.size()) {
            errors.add(scope + ": " + en.size() + " questions in English, " + fr.size() + " in French");
        }
        Map<String, QuestionShape> french = new LinkedHashMap<>();
        for (QuestionShape q : fr) {
            if (q.id() == null || french.put(q.id(), q) != null) {
                errors.add(scope + "/" + q.id() + ": duplicate or missing question id in French");
            }
        }
        Map<String, QuestionShape> english = new LinkedHashMap<>();
        en.forEach(q -> english.put(q.id(), q));
        french.keySet().stream().filter(id -> id != null && !english.containsKey(id))
                .forEach(id -> errors.add(scope + "/" + id + ": unknown question (not in English)"));
        for (QuestionShape e : en) {
            QuestionShape f = french.get(e.id());
            String key = scope + "/" + e.id();
            if (f == null) {
                errors.add(key + ": missing from the French data");
                continue;
            }
            compare(key, e, f, errors, missing);
        }
        return new Report(errors, missing);
    }

    /** Compare une question et sa variante. */
    public static void compare(String key, QuestionShape e, QuestionShape f, List<String> errors,
                               List<String> missing) {
        if (f.type() != null && e.type() != null && !e.type().equals(f.type())) {
            errors.add(key + ": type " + e.type() + " in English, " + f.type() + " in French");
        }
        if (e.optionIds().size() != f.optionIds().size()) {
            errors.add(key + ": " + e.optionIds().size() + " choices in English, " + f.optionIds().size()
                    + " in French");
        } else if (!new java.util.HashSet<>(e.optionIds()).equals(new java.util.HashSet<>(f.optionIds()))) {
            errors.add(key + ": choice ids " + e.optionIds() + " in English, " + f.optionIds() + " in French");
        }
        if (f.correctAnswer() != null && !Objects.equals(e.correctAnswer(), f.correctAnswer())) {
            errors.add(key + ": correct answer " + e.correctAnswer() + " in English, " + f.correctAnswer()
                    + " in French");
        }
        if (e.shortAnswer() && e.acceptedAnswers().stream().noneMatch(TranslationConsistency::present)) {
            errors.add(key + ": acceptedAnswers empty in English");
        }
        if (e.shortAnswer() && f.acceptedAnswers().stream().noneMatch(TranslationConsistency::present)) {
            errors.add(key + ": acceptedAnswers empty in French");
        }
        e.texts().forEach((field, value) -> {
            if (present(value) && !present(f.texts().get(field))) {
                missing.add(key + "." + field);
            }
        });
    }

    /**
     * Compare deux listes de textes qui doivent avoir la même LONGUEUR (sections d'un cours, points clés…) :
     * longueur différente = divergence ; élément français absent = manquant.
     */
    public static Report sameLength(String key, String what, List<String> en, List<String> fr) {
        if (fr == null) {
            return new Report(List.of(), List.of(key));
        }
        if (en.size() != fr.size()) {
            return new Report(List.of(key + ": " + en.size() + " " + what + " in English, " + fr.size()
                    + " in French"), List.of());
        }
        List<String> missing = new ArrayList<>();
        for (int i = 0; i < en.size(); i++) {
            if (present(en.get(i)) && !present(fr.get(i))) {
                missing.add(key + "[" + i + "]");
            }
        }
        return new Report(List.of(), missing);
    }

    /** Texte simple : manquant si l'anglais existe et pas le français. */
    public static Report text(String key, String en, String fr) {
        return present(en) && !present(fr) ? new Report(List.of(), List.of(key)) : Report.empty();
    }

    static boolean present(String value) {
        return value != null && !value.isBlank();
    }
}
