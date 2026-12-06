package com.learnai.exam;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/**
 * Examen présenté à l'apprenant : sans les bonnes réponses ni les explications. Questions et options dans un
 * ordre propre à chaque chargement (questions ratées à la tentative précédente en premier, puis mélange).
 * {@code history} : tentatives précédentes, statistiques et prochaine révision. {@code questionBankSize} : taille
 * de la banque dans laquelle {@code questions} a été tiré (story #88). {@code maxAnswerLength} : {@code null} pour
 * un choix (absent du JSON).
 */
public record ExamResponse(String courseId, String courseTitle, int passThresholdPercent,
                           List<QuestionView> questions, ExamHistory history, int questionBankSize) {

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
            return new QuestionView(q.id(), q.prompt(), options, q.type(),
                    q.isShortAnswer() ? ExamDefinition.MAX_SHORT_ANSWER_LENGTH : null);
        }
    }
}
