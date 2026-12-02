package com.learnai.placement;

import com.learnai.placement.PlacementAssessment.DomainAssessment;
import com.learnai.placement.PlacementDefinition.Domain;
import com.learnai.placement.PlacementDefinition.GoalOption;
import com.learnai.placement.PlacementDefinition.KnowledgeQuestion;
import com.learnai.placement.PlacementDefinition.Option;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Règles de positionnement (fonctions pures).
 * <p>
 * Pour chaque thème : score = bonnes réponses / questions du thème (« I don't know » compte comme faux).
 * <ul>
 *   <li>MASTERED si score ≥ {@value #MASTERY_THRESHOLD_PERCENT} % : tous les cours de l'étape (module) du thème
 *   sont validés ;</li>
 *   <li>NONE sinon : rien n'est validé.</li>
 * </ul>
 * Niveau de départ = nombre de thèmes MASTERED consécutifs depuis le début de la roadmap. Cours à valider :
 * ceux des étapes maîtrisées, dans l'ordre de la roadmap (un thème maîtrisé après un trou est validé aussi).
 */
public final class PlacementRules {

    /** Seuil de validation d'un module (inclus). */
    public static final int MASTERY_THRESHOLD_PERCENT = 80;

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
            int total = d.knowledge().size();
            int correct = (int) d.knowledge().stream()
                    .filter(k -> k.correctOptionId().equals(answers.get(k.id()))).count();
            Mastery mastery = mastery(correct, total);
            domains.add(new DomainAssessment(d.id(), d.label(), d.stepId(), correct, total,
                    scorePercent(correct, total), mastery));
            if (mastery == Mastery.MASTERED) {
                courses.addAll(coursesByStep.getOrDefault(d.stepId(), List.of()));
            }
            leading = leading && mastery == Mastery.MASTERED;
            if (leading) {
                leadingMastered++;
            }
        }
        return new PlacementAssessment(goal, definition.levels().get(leadingMastered), domains,
                List.copyOf(courses));
    }

    /** Score en pourcentage, arrondi à l'entier inférieur (0 si le thème n'a pas de question). */
    static int scorePercent(int correct, int total) {
        return total <= 0 ? 0 : correct * 100 / total;
    }

    /** Comparaison exacte en entiers (pas d'arrondi) : {@code correct / total >= 80 %}. */
    static Mastery mastery(int correct, int total) {
        boolean reached = total > 0 && correct * 100 >= MASTERY_THRESHOLD_PERCENT * total;
        return reached ? Mastery.MASTERED : Mastery.NONE;
    }

    /** Erreurs par question (vide si les réponses sont complètes et valides). */
    static Map<String, String> validate(PlacementDefinition definition, Map<String, String> answers) {
        Map<String, List<String>> optionsByQuestion = new LinkedHashMap<>();
        optionsByQuestion.put(definition.goalQuestion().id(),
                definition.goalQuestion().options().stream().map(GoalOption::id).toList());
        for (Domain d : definition.domains()) {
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
