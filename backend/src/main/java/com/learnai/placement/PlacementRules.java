package com.learnai.placement;

import com.learnai.placement.PlacementAssessment.DomainAssessment;
import com.learnai.placement.PlacementDefinition.Domain;
import com.learnai.placement.PlacementDefinition.GoalOption;
import com.learnai.placement.PlacementDefinition.KnowledgeQuestion;
import com.learnai.placement.PlacementDefinition.Option;
import com.learnai.placement.PlacementDefinition.SelfOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Règles d'attribution du niveau de départ (fonctions pures).
 * <p>
 * Pour chaque domaine : {@code self} = niveau auto-déclaré (0..3), {@code correct} = bonnes réponses aux
 * questions de connaissance, {@code total} = nombre de ces questions.
 * <ul>
 *   <li>MASTERED : toutes les réponses justes et {@code self >= 2}, ou une seule erreur et {@code self = 3} ;</li>
 *   <li>PARTIAL : sinon, au plus une erreur et {@code self >= 1} ;</li>
 *   <li>NONE : sinon (une auto-évaluation élevée sans preuve ne valide rien).</li>
 * </ul>
 * Niveau de départ = nombre de domaines MASTERED consécutifs depuis le début de la roadmap.
 * Cours validés par positionnement : tous ceux de l'étape d'un domaine MASTERED, les {@code partialCourses}
 * d'un domaine PARTIAL, dans l'ordre de la roadmap.
 */
public final class PlacementRules {

    public static final int MAX_SELF_LEVEL = 3;
    static final int COMFORTABLE = 2;

    private PlacementRules() {
    }

    /**
     * @param answers        réponses : identifiant de question -> identifiant d'option
     * @param coursesByStep  cours de chaque étape de la roadmap, dans l'ordre
     * @throws InvalidPlacementAnswersException réponse manquante, option ou question inconnue
     */
    public static PlacementAssessment evaluate(PlacementDefinition definition, Map<String, String> answers,
                                               Map<String, List<String>> coursesByStep) {
        Map<String, String> errors = validate(definition, answers);
        if (!errors.isEmpty()) {
            throw new InvalidPlacementAnswersException(errors);
        }
        GoalOption goal = definition.goalQuestion().options().stream()
                .filter(o -> o.id().equals(answers.get(definition.goalQuestion().id())))
                .findFirst().orElseThrow();

        List<DomainAssessment> domains = new ArrayList<>();
        Set<String> courses = new LinkedHashSet<>();
        int leadingMastered = 0;
        boolean leading = true;
        for (Domain d : definition.domains()) {
            int self = d.selfAssessment().options().stream()
                    .filter(o -> o.id().equals(answers.get(d.selfAssessment().id())))
                    .mapToInt(SelfOption::level).findFirst().orElseThrow();
            int correct = (int) d.knowledge().stream()
                    .filter(k -> k.correctOptionId().equals(answers.get(k.id()))).count();
            Mastery mastery = mastery(self, correct, d.knowledge().size());
            domains.add(new DomainAssessment(d.id(), d.label(), self, correct, d.knowledge().size(), mastery));

            List<String> stepCourses = coursesByStep.getOrDefault(d.stepId(), List.of());
            if (mastery == Mastery.MASTERED) {
                courses.addAll(stepCourses);
            } else if (mastery == Mastery.PARTIAL) {
                // Ordre de la roadmap ; les cours absents de la roadmap sont ignorés.
                stepCourses.stream().filter(d.partialCourses()::contains).forEach(courses::add);
            }
            leading = leading && mastery == Mastery.MASTERED;
            if (leading) {
                leadingMastered++;
            }
        }
        return new PlacementAssessment(goal, definition.levels().get(leadingMastered), domains,
                List.copyOf(courses));
    }

    static Mastery mastery(int self, int correct, int total) {
        int mistakes = total - correct;
        if ((mistakes == 0 && self >= COMFORTABLE) || (mistakes <= 1 && self == MAX_SELF_LEVEL)) {
            return Mastery.MASTERED;
        }
        if (mistakes <= 1 && self >= 1) {
            return Mastery.PARTIAL;
        }
        return Mastery.NONE;
    }

    /** Erreurs par question (vide si les réponses sont complètes et valides). */
    static Map<String, String> validate(PlacementDefinition definition, Map<String, String> answers) {
        Map<String, List<String>> optionsByQuestion = new LinkedHashMap<>();
        optionsByQuestion.put(definition.goalQuestion().id(),
                definition.goalQuestion().options().stream().map(GoalOption::id).toList());
        for (Domain d : definition.domains()) {
            optionsByQuestion.put(d.selfAssessment().id(),
                    d.selfAssessment().options().stream().map(SelfOption::id).toList());
            for (KnowledgeQuestion k : d.knowledge()) {
                optionsByQuestion.put(k.id(), k.options().stream().map(Option::id).toList());
            }
        }
        Map<String, String> safeAnswers = Optional.ofNullable(answers).orElse(Map.of());
        Map<String, String> errors = new LinkedHashMap<>();
        optionsByQuestion.forEach((question, options) -> {
            String answer = safeAnswers.get(question);
            if (answer == null || answer.isBlank()) {
                errors.put(question, "Please answer this question.");
            } else if (!options.contains(answer)) {
                errors.put(question, "Unknown answer option.");
            }
        });
        safeAnswers.keySet().stream()
                .filter(q -> !optionsByQuestion.containsKey(q))
                .forEach(q -> errors.put(q, "Unknown question."));
        return errors;
    }
}
