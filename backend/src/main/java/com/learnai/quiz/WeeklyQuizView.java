package com.learnai.quiz;

import com.learnai.exam.ExamResponse;
import java.util.List;

/**
 * Story #48 : quiz de rappel hebdomadaire de la semaine {@code weekStart} (lundi) ; le suivant est proposé à partir
 * de {@code nextWeekStart}. Questions dans la langue de la requête, avec leur correction si déjà répondues
 * ({@code correction}, null sinon) ; {@code summary} renseigné une fois le quiz terminé.
 */
public record WeeklyQuizView(String roadmapId, String weekStart, String nextWeekStart, int reviewThresholdPercent,
                             List<Question> questions, boolean completed, WeeklyQuizSummary summary) {

    /** {@code id} = {@code courseId:questionId} ; module ({@code stepId}/{@code stepTitle}) et cours d'origine. */
    public record Question(String id, String stepId, String stepTitle, String courseId, String courseTitle,
                           ExamResponse.QuestionView question, WeeklyQuizResult correction) {
    }
}
