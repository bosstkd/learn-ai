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
    }

    /** Modification : {@code fingerprint} = empreinte de la version affichée (409 si elle a changé depuis). */
    public record QuestionUpdate(String fingerprint, AdminQuestion question) {
    }

    /** Arbitrage : champs du conflit dont la version faite en base est rétablie (vide = le fichier relu reste). */
    public record ConflictResolution(List<String> keepDatabase) {
    }
}
