package com.learnai.exam;

import com.learnai.error.ErrorCode;
import java.util.List;

/** Corps des requêtes d'administration de la banque d'examen (story #102). */
public final class ExamAdminRequests {

    private ExamAdminRequests() {
    }

    /**
     * Question au FORMAT DES FICHIERS d'examen ({@code type} absent = CHOICE ; vrai/faux sans {@code options}).
     */
    public record AdminQuestion(String id, String type, String prompt, List<ExamDefinition.Option> options,
                                String correctOptionId, List<String> acceptedAnswers, String explanation,
                                Integer section, List<String> formerIds,
                                @com.fasterxml.jackson.annotation.JsonInclude(
                                        com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                                ExamDefinition.Translation fr) {

        /** Question sans variante française (story #128). */
        public AdminQuestion(String id, String type, String prompt, List<ExamDefinition.Option> options,
                             String correctOptionId, List<String> acceptedAnswers, String explanation,
                             Integer section, List<String> formerIds) {
            this(id, type, prompt, options, correctOptionId, acceptedAnswers, explanation, section, formerIds, null);
        }

        /**
         * Question du modèle, identifiant {@code questionId} ({@code type} absent = CHOICE).
         *
         * @throws InvalidExamQuestionException type inconnu (400)
         */
        /**
         * Story #111 : question du modèle au format des fichiers (valeurs par défaut omises : {@code type} CHOICE,
         * options d'un vrai/faux, listes vides), forme stockée de la banque de rappel en base.
         */
        public static AdminQuestion of(ExamDefinition.Question q) {
            boolean choice = q.type() == ExamDefinition.QuestionType.CHOICE;
            return new AdminQuestion(q.id(), choice ? null : q.type().name(), q.prompt(),
                    choice ? List.copyOf(q.options()) : null, q.correctOptionId(),
                    q.acceptedAnswers().isEmpty() ? null : List.copyOf(q.acceptedAnswers()), q.explanation(),
                    q.section(), q.formerIds().isEmpty() ? null : List.copyOf(q.formerIds()), q.fr());
        }

        public ExamDefinition.Question toQuestion(String questionId) {
            ExamDefinition.QuestionType parsed;
            try {
                parsed = type == null || type.isBlank() ? ExamDefinition.QuestionType.CHOICE
                        : ExamDefinition.QuestionType.valueOf(type.trim().toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new InvalidExamQuestionException("type", ErrorCode.EXAM_UNKNOWN_QUESTION_TYPE);
            }
            return new ExamDefinition.Question(questionId, prompt, options, correctOptionId, explanation, parsed,
                    acceptedAnswers, section, formerIds, fr);
        }
    }

    /**
     * Story #30 : banque ENTIÈRE d'un cours ({@code PUT /api/admin/exams/courses/{courseId}}) ; {@code fingerprint}
     * = empreinte de la banque affichée (409 si elle a changé depuis).
     */
    public record BankUpdate(String fingerprint, List<AdminQuestion> questions) {
    }

    /** Modification : {@code fingerprint} = empreinte de la version affichée (409 si elle a changé depuis). */
    public record QuestionUpdate(String fingerprint, AdminQuestion question) {
    }

    /** Arbitrage : champs du conflit dont la version faite en base est rétablie (vide = le fichier relu reste). */
    public record ConflictResolution(List<String> keepDatabase) {
    }
}
