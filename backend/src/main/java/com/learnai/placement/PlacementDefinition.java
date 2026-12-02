package com.learnai.placement;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.data.annotation.PersistenceCreator;

/**
 * Questionnaire de positionnement (fichier JSON du classpath) : une question d'objectif, puis la banque de
 * questions de connaissance de chaque thème (programmation Python, maths, ML, deep learning), chaque thème
 * étant rattaché à une étape (module) de la roadmap.
 * {@code levels} : niveaux de départ, indexés par le nombre de domaines maîtrisés consécutifs depuis le
 * début de la roadmap (taille = nombre de domaines + 1).
 */
public record PlacementDefinition(String id, String title, GoalQuestion goalQuestion, List<Domain> domains,
                                  List<Level> levels) {

    /**
     * Questions de connaissance minimales par thème pour tolérer une erreur au seuil de maîtrise :
     * plus petit {@code n} tel que {@code (n - 1) / n >= 80 %}, soit 5 (avec 3 questions, il fallait 3/3).
     */
    public static final int MIN_KNOWLEDGE_PER_DOMAIN =
            (100 + (100 - PlacementRules.MASTERY_THRESHOLD_PERCENT) - 1) / (100 - PlacementRules.MASTERY_THRESHOLD_PERCENT);
    /** Entre 10 et 21 questions : 1 question d'objectif + 4 thèmes de {@link #MIN_KNOWLEDGE_PER_DOMAIN} questions. */
    public static final int MIN_QUESTIONS = 10;
    public static final int MAX_QUESTIONS = 1 + 4 * MIN_KNOWLEDGE_PER_DOMAIN;
    /** Durée estimée totale strictement inférieure à 10 minutes. */
    public static final int MAX_TOTAL_SECONDS = 10 * 60;

    public record GoalQuestion(String id, String prompt, int estimatedSeconds, List<GoalOption> options) {
    }

    public record GoalOption(String id, String label, String focus) {
    }

    /**
     * Thème : ses questions de connaissance ; maîtrisé, il valide tous les cours de l'étape {@code stepId}.
     * {@code partialCourses} et {@code selfAssessment} : champs du PREMIER format (story #34 : auto-évaluation
     * notée et maîtrise partielle), présents seulement dans l'historique ({@code placement-history/}) pour que les
     * résultats de cette époque retrouvent leur questionnaire exact (story #88) ; refusés dans un questionnaire en
     * service ; absents du JSON quand ils sont nuls (empreinte des versions actuelles inchangée).
     */
    public record Domain(String id, String label, String stepId, List<KnowledgeQuestion> knowledge,
                         @JsonInclude(JsonInclude.Include.NON_NULL) List<String> partialCourses,
                         @JsonInclude(JsonInclude.Include.NON_NULL) SelfAssessment selfAssessment) {

        @PersistenceCreator
        public Domain {
        }

        public Domain(String id, String label, String stepId, List<KnowledgeQuestion> knowledge) {
            this(id, label, stepId, knowledge, null, null);
        }
    }

    /** Question d'auto-évaluation du premier format (historique seulement) : {@code level} 0 à 3 par option. */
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
        return 1 + domains.stream().mapToInt(d -> d.knowledge().size()).sum();
    }

    public int totalSeconds() {
        return goalQuestion.estimatedSeconds() + domains.stream()
                .mapToInt(d -> d.knowledge().stream().mapToInt(KnowledgeQuestion::estimatedSeconds).sum())
                .sum();
    }

    /** Identifiants de toutes les questions, dans l'ordre de présentation (auto-évaluation d'un ancien format comprise). */
    public List<String> questionIds() {
        List<String> ids = new ArrayList<>();
        ids.add(goalQuestion.id());
        for (Domain d : domains) {
            if (d.selfAssessment() != null) {
                ids.add(d.selfAssessment().id());
            }
            d.knowledge().forEach(k -> ids.add(k.id()));
        }
        return ids;
    }

    /** Vérifie la cohérence du fichier ; lève {@link IllegalStateException} au premier défaut. */
    public void validate() {
        require(goalQuestion != null && domains != null && !domains.isEmpty() && levels != null,
                "goalQuestion, domains and levels are required");
        require(questionCount() >= MIN_QUESTIONS && questionCount() <= MAX_QUESTIONS,
                "between " + MIN_QUESTIONS + " and " + MAX_QUESTIONS + " questions");
        require(totalSeconds() < MAX_TOTAL_SECONDS, "estimated duration must stay under 10 minutes");
        require(levels.size() == domains.size() + 1, "one level per number of mastered domains (0.." + domains.size() + ")");
        Set<String> ids = new HashSet<>();
        for (String id : questionIds()) {
            require(id != null && ids.add(id), "duplicate or missing question id: " + id);
        }
        require(!goalQuestion.options().isEmpty(), "goal question needs options");
        requireUnique(goalQuestion.options().stream().map(GoalOption::id).toList(), goalQuestion.id());
        requireUnique(domains.stream().map(Domain::stepId).toList(), "domains (one domain per step)");
        for (Domain d : domains) {
            require(d.stepId() != null, "domain " + d.id() + " needs a stepId");
            require(d.partialCourses() == null && d.selfAssessment() == null, "domain " + d.id()
                    + ": partialCourses and selfAssessment belong to the first format (placement-history only)");
            require(d.knowledge() != null && d.knowledge().size() >= MIN_KNOWLEDGE_PER_DOMAIN, "domain " + d.id()
                    + " needs at least " + MIN_KNOWLEDGE_PER_DOMAIN + " knowledge questions (one mistake tolerated at "
                    + PlacementRules.MASTERY_THRESHOLD_PERCENT + " %)");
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
