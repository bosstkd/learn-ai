package com.learnai.exam;

import java.util.List;

/** Examen présenté à l'apprenant : sans les bonnes réponses ni les explications. */
public record ExamResponse(String courseId, String courseTitle, int passThresholdPercent,
                           List<QuestionView> questions) {

    public record QuestionView(String id, String prompt, List<ExamDefinition.Option> options) {
    }
}
