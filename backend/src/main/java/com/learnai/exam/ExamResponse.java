package com.learnai.exam;

import java.util.List;

/**
 * Examen présenté à l'apprenant : sans les bonnes réponses ni les explications. Questions et options dans un
 * ordre propre à chaque chargement (questions ratées à la tentative précédente en premier, puis mélange).
 * {@code history} : tentatives précédentes, statistiques et prochaine révision. {@code questionBankSize} : taille
 * de la banque dans laquelle {@code questions} a été tiré (story #88).
 */
public record ExamResponse(String courseId, String courseTitle, int passThresholdPercent,
                           List<QuestionView> questions, ExamHistory history, int questionBankSize) {

    public record QuestionView(String id, String prompt, List<ExamDefinition.Option> options) {
    }
}
