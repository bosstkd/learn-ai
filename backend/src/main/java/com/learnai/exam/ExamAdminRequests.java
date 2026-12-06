package com.learnai.exam;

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
                                Integer section, List<String> formerIds) {

        /**
         * Question du modèle, identifiant {@code questionId} ({@code type} absent = CHOICE).
         *
         * @throws InvalidExamQuestionException type inconnu (400)
         */
        public ExamDefinition.Question toQuestion(String questionId) {
            ExamDefinition.QuestionType parsed;
            try {
                parsed = type == null || type.isBlank() ? ExamDefinition.QuestionType.CHOICE
                        : ExamDefinition.QuestionType.valueOf(type.trim().toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new InvalidExamQuestionException("type", "Unknown question type.");
            }
            return new ExamDefinition.Question(questionId, prompt, options, correctOptionId, explanation, parsed,
                    acceptedAnswers, section, formerIds);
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
