package com.learnai.placement;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Questionnaire de positionnement (fichier JSON du classpath) : une question d'objectif, puis pour chaque
 * domaine (programmation, maths, ML) une auto-évaluation et quelques questions de connaissance.
 * {@code levels} : niveaux de départ, indexés par le nombre de domaines maîtrisés consécutifs depuis le
 * début de la roadmap (taille = nombre de domaines + 1).
 */
public record PlacementDefinition(String id, String title, GoalQuestion goalQuestion, List<Domain> domains,
                                  List<Level> levels) {

    /** Au plus 15 questions (critère d'acceptation). */
    public static final int MAX_QUESTIONS = 15;
    /** Durée estimée totale strictement inférieure à 5 minutes. */
    public static final int MAX_TOTAL_SECONDS = 5 * 60;

    public record GoalQuestion(String id, String prompt, int estimatedSeconds, List<GoalOption> options) {
    }

    public record GoalOption(String id, String label, String focus) {
    }

    /** {@code partialCourses} : cours validés quand le domaine est partiellement maîtrisé. */
    public record Domain(String id, String label, String stepId, List<String> partialCourses,
                         SelfAssessment selfAssessment, List<KnowledgeQuestion> knowledge) {
    }

    /** Auto-évaluation : chaque option porte un niveau de 0 (aucun) à 3 (avancé). */
    public record SelfAssessment(String id, String prompt, int estimatedSeconds, List<SelfOption> options) {
    }

    public record SelfOption(String id, String label, int level) {
    }

    public record KnowledgeQuestion(String id, String prompt, int estimatedSeconds, String correctOptionId,
                                    List<Option> options) {
    }

    public record Option(String id, String label) {
    }

    public record Level(String id, String title, String description) {
    }

    public int questionCount() {
        return 1 + domains.stream().mapToInt(d -> 1 + d.knowledge().size()).sum();
    }

    public int totalSeconds() {
        return goalQuestion.estimatedSeconds() + domains.stream()
                .mapToInt(d -> d.selfAssessment().estimatedSeconds()
                        + d.knowledge().stream().mapToInt(KnowledgeQuestion::estimatedSeconds).sum())
                .sum();
    }

    /** Identifiants de toutes les questions, dans l'ordre de présentation. */
    public List<String> questionIds() {
        List<String> ids = new ArrayList<>();
        ids.add(goalQuestion.id());
        for (Domain d : domains) {
            ids.add(d.selfAssessment().id());
            d.knowledge().forEach(k -> ids.add(k.id()));
        }
        return ids;
    }

    /** Vérifie la cohérence du fichier ; lève {@link IllegalStateException} au premier défaut. */
    public void validate() {
        require(goalQuestion != null && domains != null && !domains.isEmpty() && levels != null,
                "goalQuestion, domains and levels are required");
        require(questionCount() <= MAX_QUESTIONS, "at most " + MAX_QUESTIONS + " questions");
        require(totalSeconds() < MAX_TOTAL_SECONDS, "estimated duration must stay under 5 minutes");
        require(levels.size() == domains.size() + 1, "one level per number of mastered domains (0.." + domains.size() + ")");
        Set<String> ids = new HashSet<>();
        for (String id : questionIds()) {
            require(id != null && ids.add(id), "duplicate or missing question id: " + id);
        }
        require(!goalQuestion.options().isEmpty(), "goal question needs options");
        requireUnique(goalQuestion.options().stream().map(GoalOption::id).toList(), goalQuestion.id());
        for (Domain d : domains) {
            require(d.stepId() != null, "domain " + d.id() + " needs a stepId");
            SelfAssessment self = d.selfAssessment();
            requireUnique(self.options().stream().map(SelfOption::id).toList(), self.id());
            require(self.options().stream().allMatch(o -> o.level() >= 0 && o.level() <= PlacementRules.MAX_SELF_LEVEL),
                    "self-assessment levels must be between 0 and " + PlacementRules.MAX_SELF_LEVEL);
            require(!d.knowledge().isEmpty(), "domain " + d.id() + " needs knowledge questions");
            for (KnowledgeQuestion k : d.knowledge()) {
                List<String> optionIds = k.options().stream().map(Option::id).toList();
                requireUnique(optionIds, k.id());
                require(optionIds.contains(k.correctOptionId()), "question " + k.id() + " has no valid correct option");
            }
        }
    }

    private static void requireUnique(List<String> optionIds, String questionId) {
        require(!optionIds.isEmpty() && new HashSet<>(optionIds).size() == optionIds.size(),
                "question " + questionId + " needs unique options");
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException("Invalid placement questionnaire: " + message);
        }
    }
}
