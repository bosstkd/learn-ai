package com.learnai.exam;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/**
 * Examen présenté à l'apprenant : sans les bonnes réponses ni les explications. Questions et options dans un
 * ordre propre à chaque chargement (questions ratées lors de leur dernier passage en premier, puis mélange).
 * {@code history} : tentatives précédentes, statistiques et prochaine révision. {@code questionBankSize} : taille
 * de la banque dans laquelle {@code questions} a été tiré (story #88). {@code maxAnswerLength} : {@code null} pour
 * un choix (absent du JSON). {@code repeatedQuestions} (story #42) : nombre de questions tirées qui avaient déjà
 * été posées à la dernière tentative ET réussies (0 = toutes différentes ; > 0 seulement si la banque ne permet pas
 * mieux). {@code recalledQuestions} (story #125) : questions ratées à la dernière tentative reposées tout de suite
 * (rappel actif).
 */
public record ExamResponse(String courseId, String courseTitle, int passThresholdPercent,
                           List<QuestionView> questions, ExamHistory history, int questionBankSize,
                           int repeatedQuestions, int recalledQuestions, boolean codeExercise) {

    /** Story #61 : sans exercice de code (champ posé ensuite par {@link #withCodeExercise}). */
    public ExamResponse(String courseId, String courseTitle, int passThresholdPercent,
                        List<QuestionView> questions, ExamHistory history, int questionBankSize,
                        int repeatedQuestions, int recalledQuestions) {
        this(courseId, courseTitle, passThresholdPercent, questions, history, questionBankSize, repeatedQuestions,
                recalledQuestions, false);
    }

    /** Story #61 : {@code codeExercise} = l'examen a un exercice de code (GET /api/exams/{id}/exercise). */
    public ExamResponse withCodeExercise(boolean value) {
        return new ExamResponse(courseId, courseTitle, passThresholdPercent, questions, history, questionBankSize,
                repeatedQuestions, recalledQuestions, value);
    }

    /** Sans question ratée reposée. */
    public ExamResponse(String courseId, String courseTitle, int passThresholdPercent,
                        List<QuestionView> questions, ExamHistory history, int questionBankSize,
                        int repeatedQuestions) {
        this(courseId, courseTitle, passThresholdPercent, questions, history, questionBankSize, repeatedQuestions, 0);
    }

    /** Sans questions reposées (correction rejouée, tests). */
    public ExamResponse(String courseId, String courseTitle, int passThresholdPercent,
                        List<QuestionView> questions, ExamHistory history, int questionBankSize) {
        this(courseId, courseTitle, passThresholdPercent, questions, history, questionBankSize, 0);
    }

    /**
     * Question présentée : {@code type} = CHOICE (répondre par l'identifiant d'une option) ou SHORT_ANSWER
     * ({@code options} vide, répondre par un texte d'au plus {@code maxAnswerLength} caractères).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record QuestionView(String id, String prompt, List<ExamDefinition.Option> options,
                               ExamDefinition.QuestionType type, Integer maxAnswerLength) {

        public QuestionView(String id, String prompt, List<ExamDefinition.Option> options) {
            this(id, prompt, options, ExamDefinition.QuestionType.CHOICE, null);
        }

        public static QuestionView of(ExamDefinition.Question q, List<ExamDefinition.Option> options) {
            return new QuestionView(q.id(), q.servedPrompt(), q.servedOptions(options), q.type(),
                    q.isShortAnswer() ? ExamDefinition.MAX_SHORT_ANSWER_LENGTH : null);
        }
    }
}
