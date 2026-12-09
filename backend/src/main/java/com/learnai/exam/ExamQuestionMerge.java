package com.learnai.exam;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * Fusion à trois voies d'une question d'examen (story #101, calcul pur) : {@code base} = version du fichier importée
 * en dernier (journal {@link ExamQuestionRevision}), {@code database} = version actuelle en base (modifiée
 * directement), {@code file} = nouvelle version du fichier relu. Champ par champ ({@link #FIELDS}) : modifié d'un
 * seul côté => ce côté ; modifié des deux côtés à l'identique => cette valeur ; modifié des deux côtés
 * différemment => CONFLIT, le fichier relu l'emporte (la version en base reste dans le journal). La position vient
 * toujours du fichier. Une fusion qui rendrait la question incohérente ({@link ExamDefinition#validate}) est
 * abandonnée au profit du fichier (tous les champs modifiés en base comptent alors comme conflits).
 */
public final class ExamQuestionMerge {

    /** Champs fusionnés (nom JSON du fichier d'examen -> valeur). */
    public static final Map<String, Function<ExamQuestion, Object>> FIELDS = fields();

    private ExamQuestionMerge() {
    }

    /** Résultat : question à écrire (empreinte de fichier = {@code file}), champs gardés de la base, conflits. */
    public record Result(ExamQuestion merged, List<String> keptFromDatabase, List<String> conflicts) {

        public boolean clean() {
            return conflicts.isEmpty();
        }
    }

    /** Champs dont la valeur diffère entre deux versions (dans l'ordre de {@link #FIELDS}). */
    public static List<String> changedFields(ExamQuestion from, ExamQuestion to) {
        List<String> changed = new ArrayList<>();
        FIELDS.forEach((name, get) -> {
            if (!Objects.equals(get.apply(from), get.apply(to))) {
                changed.add(name);
            }
        });
        return changed;
    }

    public static Result merge(ExamQuestion base, ExamQuestion database, ExamQuestion file) {
        Map<String, Object> values = new LinkedHashMap<>();
        List<String> kept = new ArrayList<>();
        List<String> conflicts = new ArrayList<>();
        FIELDS.forEach((name, get) -> {
            Object b = get.apply(base);
            Object d = get.apply(database);
            Object f = get.apply(file);
            if (Objects.equals(d, b) || Objects.equals(d, f)) {
                values.put(name, f);
            } else if (Objects.equals(f, b)) {
                values.put(name, d);
                kept.add(name);
            } else {
                values.put(name, f);
                conflicts.add(name);
            }
        });
        ExamQuestion merged = build(file, values);
        if (!kept.isEmpty() && !isValid(merged)) {
            List<String> all = new ArrayList<>(conflicts);
            kept.forEach(all::add);
            return new Result(file, List.of(), List.copyOf(all));
        }
        return new Result(merged, List.copyOf(kept), List.copyOf(conflicts));
    }

    /**
     * Arbitrage (story #102, pur) : {@code target} dont les champs {@code names} prennent la valeur de {@code from}
     * (identifiant, position et empreinte de fichier de {@code target}).
     */
    public static ExamQuestion withFields(ExamQuestion target, ExamQuestion from, java.util.Collection<String> names) {
        Map<String, Object> values = new LinkedHashMap<>();
        FIELDS.forEach((name, get) -> values.put(name, get.apply(names.contains(name) ? from : target)));
        return build(target, values);
    }

    @SuppressWarnings("unchecked")
    private static ExamQuestion build(ExamQuestion file, Map<String, Object> v) {
        return new ExamQuestion(file.id(), file.courseId(), file.questionId(), file.position(),
                (ExamDefinition.QuestionType) v.get("type"), (com.learnai.i18n.LocalizedText) v.get("prompt"),
                (List<ExamQuestion.Choice>) v.get("options"), (String) v.get("correctOptionId"),
                (com.learnai.i18n.LocalizedList) v.get("acceptedAnswers"),
                (com.learnai.i18n.LocalizedText) v.get("explanation"), (Integer) v.get("section"),
                (List<String>) v.get("formerIds"), file.sourceSha256());
    }

    /** La question seule forme-t-elle une question valide (règles de {@link ExamDefinition#validate}, hors taille) ? */
    static boolean isValid(ExamQuestion q) {
        try {
            ExamDefinition.validateQuestion(q.toQuestion());
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * Valeur d'un champ au FORMAT DU FICHIER (affichage de l'arbitrage, story #128) : texte anglais seul tant qu'il
     * n'a pas de variante française, sinon {@code {en, fr}} ; options en {@code {id, label}} anglais (+ {@code fr}).
     */
    public static Object displayed(String name, ExamQuestion q) {
        if (q == null) {
            return null;
        }
        Object value = FIELDS.get(name).apply(q);
        if (value instanceof com.learnai.i18n.LocalizedText text) {
            return text.fr() == null ? text.en() : text;
        }
        if (value instanceof com.learnai.i18n.LocalizedList list) {
            return list.fr() == null ? list.en() : list;
        }
        if ("options".equals(name)) {
            return q.choices().stream().map(c -> c.label() == null || c.label().fr() == null
                    ? (Object) c.english() : c).toList();
        }
        return value;
    }

    private static Map<String, Function<ExamQuestion, Object>> fields() {
        Map<String, Function<ExamQuestion, Object>> f = new LinkedHashMap<>();
        f.put("type", ExamQuestion::type);
        f.put("prompt", ExamQuestion::promptText); // story #128 : texte par langue (variante française comprise)
        f.put("options", ExamQuestion::choices);
        f.put("correctOptionId", ExamQuestion::correctOptionId);
        f.put("acceptedAnswers", ExamQuestion::acceptedAnswersText);
        f.put("explanation", ExamQuestion::explanationText);
        f.put("section", ExamQuestion::section);
        f.put("formerIds", ExamQuestion::formerIds);
        return java.util.Collections.unmodifiableMap(f);
    }
}
