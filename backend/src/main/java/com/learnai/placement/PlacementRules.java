package com.learnai.placement;

import com.learnai.error.FieldErrors;
import com.learnai.error.ErrorCode;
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
 *   <li>MASTERED si score ≥ {@value #MASTERY_THRESHOLD_PERCENT} % OU si le thème compte au moins
 *   {@value #MIN_QUESTIONS_FOR_TOLERANCE} questions et au plus {@value #TOLERATED_ERRORS_PER_DOMAIN} erreur
 *   ({@link #isMastered}) : tous les cours de l'étape (module) du thème sont validés. Avec 5 questions par thème
 *   (questionnaire actuel) les deux conditions coïncident (4/5) ; la tolérance d'une erreur s'applique aussi aux
 *   anciens résultats à 3 questions par thème (2/3, migration {@link PlacementResultErrorToleranceMigration}) ;</li>
 *   <li>NONE sinon : rien n'est validé.</li>
 * </ul>
 * Niveau de départ = nombre de thèmes MASTERED consécutifs depuis le début de la roadmap. Cours à valider :
 * ceux des étapes maîtrisées, dans l'ordre de la roadmap (un thème maîtrisé après un trou est validé aussi).
 */
public final class PlacementRules {

    /** Seuil de validation d'un module (inclus). */
    public static final int MASTERY_THRESHOLD_PERCENT = 80;
    /** Erreurs tolérées par thème quel que soit son nombre de questions (≥ {@link #MIN_QUESTIONS_FOR_TOLERANCE}). */
    public static final int TOLERATED_ERRORS_PER_DOMAIN = 1;
    /** En dessous, une erreur pèse trop (1/2) : seule la règle des 80 % s'applique. */
    public static final int MIN_QUESTIONS_FOR_TOLERANCE = 3;

    private PlacementRules() {
    }

    /**
     * @param answers        réponses : identifiant de question -> identifiant d'option
     * @param coursesByStep  cours de chaque étape de la roadmap, dans l'ordre
     * @throws InvalidPlacementAnswersException réponse manquante, option ou question inconnue
     */
    public static PlacementAssessment evaluate(PlacementDefinition definition, Map<String, String> answers,
                                               Map<String, List<String>> coursesByStep) {
        FieldErrors errors = validateCoded(definition, answers);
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

    /**
     * Thème maîtrisé : {@code correct / total >= 80 %} (comparaison exacte en entiers) ou, à partir de
     * {@value #MIN_QUESTIONS_FOR_TOLERANCE} questions, au plus {@value #TOLERATED_ERRORS_PER_DOMAIN} erreur.
     */
    public static boolean isMastered(int correct, int total) {
        if (total <= 0 || correct < 0) {
            return false;
        }
        return correct * 100 >= MASTERY_THRESHOLD_PERCENT * total
                || (total >= MIN_QUESTIONS_FOR_TOLERANCE && correct >= total - TOLERATED_ERRORS_PER_DOMAIN);
    }

    static Mastery mastery(int correct, int total) {
        return isMastered(correct, total) ? Mastery.MASTERED : Mastery.NONE;
    }

    /** Erreurs par question (vide si les réponses sont complètes et valides). */
    static Map<String, String> validate(PlacementDefinition definition, Map<String, String> answers) {
        return validateCoded(definition, answers).messages();
    }

    /** Erreurs par question, codées (story #117). */
    static FieldErrors validateCoded(PlacementDefinition definition, Map<String, String> answers) {
        Map<String, List<String>> optionsByQuestion = new LinkedHashMap<>();
        optionsByQuestion.put(definition.goalQuestion().id(),
                definition.goalQuestion().options().stream().map(GoalOption::id).toList());
        for (Domain d : definition.domains()) {
            for (KnowledgeQuestion k : d.knowledge()) {
                optionsByQuestion.put(k.id(), k.options().stream().map(Option::id).toList());
            }
        }
        Map<String, String> safeAnswers = Optional.ofNullable(answers).orElse(Map.of());
        FieldErrors errors = new FieldErrors();
        optionsByQuestion.forEach((question, options) -> {
            String answer = safeAnswers.get(question);
            if (answer == null || answer.isBlank()) {
                errors.put(question, ErrorCode.PLACEMENT_ANSWER_REQUIRED);
            } else if (!options.contains(answer)) {
                errors.put(question, ErrorCode.PLACEMENT_UNKNOWN_OPTION);
            }
        });
        safeAnswers.keySet().stream()
                .filter(q -> !optionsByQuestion.containsKey(q))
                .forEach(q -> errors.put(q, ErrorCode.UNKNOWN_QUESTION));
        return errors;
    }
}
