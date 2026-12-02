package com.learnai.exam;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Examen d'un cours ({@code resources/exams/<courseId>.json}) : BANQUE de questions à choix unique, avec la bonne
 * réponse et une explication (rappel affiché après la correction, ancrage de l'information). Chaque passage tire
 * {@link #questionsPerAttempt()} questions de la banque ({@code ExamService.draw}, story #88).
 */
public record ExamDefinition(String courseId, List<Question> questions) {

    public static final int MIN_QUESTIONS = 3;
    public static final int MAX_QUESTIONS = 30;

    /** Questions posées à chaque passage (toute la banque si elle est plus petite). */
    public static final int QUESTIONS_PER_ATTEMPT = 4;

    /**
     * Taille minimale de la banque des examens livrés (2 x {@link #QUESTIONS_PER_ATTEMPT}) : deux passages
     * successifs peuvent ne partager aucune question. Vérifiée par {@code ExamQualityTest} (pas au démarrage : un
     * examen de test peut être plus petit).
     */
    public static final int MIN_BANK_SIZE = 2 * QUESTIONS_PER_ATTEMPT;

    /** Temps estimé pour répondre à une question (lecture, réflexion, relecture de la correction). */
    public static final int MINUTES_PER_QUESTION = 1;

    /** Nombre de questions d'un passage. */
    public int questionsPerAttempt() {
        return questions == null ? 0 : Math.min(QUESTIONS_PER_ATTEMPT, questions.size());
    }

    /** Durée estimée d'un passage de l'examen (minutes). */
    public int estimatedMinutes() {
        return questionsPerAttempt() * MINUTES_PER_QUESTION;
    }

    public record Question(String id, String prompt, List<Option> options, String correctOptionId,
                           String explanation) {
    }

    public record Option(String id, String label) {
    }

    /** @throws IllegalArgumentException examen incomplet ou incohérent (le démarrage échoue) */
    public void validate(String expectedCourseId) {
        require(expectedCourseId.equals(courseId), "courseId must be the file name (" + expectedCourseId + ")");
        require(questions != null && questions.size() >= MIN_QUESTIONS && questions.size() <= MAX_QUESTIONS,
                "between " + MIN_QUESTIONS + " and " + MAX_QUESTIONS + " questions expected");
        Set<String> ids = new HashSet<>();
        for (Question q : questions) {
            require(notBlank(q.id()) && ids.add(q.id()), "question ids must be unique and not blank");
            require(notBlank(q.prompt()), "question " + q.id() + ": prompt is required");
            require(notBlank(q.explanation()), "question " + q.id() + ": explanation is required");
            require(q.options() != null && q.options().size() >= 2, "question " + q.id() + ": 2 options or more");
            Set<String> optionIds = new HashSet<>();
            Set<String> labels = new HashSet<>();
            for (Option o : q.options()) {
                require(notBlank(o.id()) && optionIds.add(o.id()) && notBlank(o.label()),
                        "question " + q.id() + ": option ids must be unique, labels not blank");
                require(labels.add(o.label().trim().toLowerCase(java.util.Locale.ROOT)),
                        "question " + q.id() + ": option labels must be unique");
            }
            require(optionIds.contains(q.correctOptionId()),
                    "question " + q.id() + ": correctOptionId must be one of the options");
        }
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException("Invalid exam: " + message);
        }
    }
}
