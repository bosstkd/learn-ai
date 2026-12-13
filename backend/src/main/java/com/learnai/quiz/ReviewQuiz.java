package com.learnai.quiz;

import com.learnai.exam.ExamResponse;
import java.util.List;

/**
 * Story #140 : quiz de révision MIXTE : questions des examens des cours validés de la roadmap, ENTRELACÉES d'un cours à
 * l'autre (pratique entrelacée). Ne compte ni pour un examen ni pour la répétition espacée
 * ({@code countsTowardsExam} = false). {@code id} d'une question = {@code courseId:questionId}.
 * Story #65 : tirage PONDÉRÉ par le score d'examen ({@link ReviewQuizPlan}) ; {@code courses} = un thème par cours
 * tiré (score retenu, null = aucune tentative, nombre de questions) ; {@code reviewThresholdPercent} = seuil sous
 * lequel l'écran signale un thème à retravailler.
 */
public record ReviewQuiz(String roadmapId, int validatedCourses, List<QuizQuestion> questions,
                         boolean countsTowardsExam, List<Theme> courses, int minValidatedCourses,
                         int reviewThresholdPercent) {

    public record QuizQuestion(String id, String courseId, String courseTitle, ExamResponse.QuestionView question) {
    }

    /** Thème (cours) du quiz : {@code examScorePercent} null = validé sans tentative d'examen. */
    public record Theme(String courseId, String courseTitle, Integer examScorePercent, int questions) {
    }
}
