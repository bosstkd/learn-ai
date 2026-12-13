package com.learnai.quiz;

import com.learnai.exam.ExamResponse;
import com.learnai.exam.ExamService;
import java.util.List;

/**
 * Story #140 : quiz de révision MIXTE : questions des examens des cours validés de la roadmap, ENTRELACÉES d'un cours à
 * l'autre (pratique entrelacée). Ne compte ni pour un examen ni pour la répétition espacée
 * ({@code countsTowardsExam} = false). {@code id} d'une question = {@code courseId:questionId}.
 * Story #65 : tirage PONDÉRÉ par le score d'examen ({@link ReviewQuizPlan}) ; {@code courses} = un thème par cours
 * tiré (score retenu, null = aucune tentative, nombre de questions) ; {@code reviewThresholdPercent} = seuil sous
 * lequel l'écran signale un thème à retravailler. Story #163 : le tirage tient compte aussi des dernières réponses au
 * quiz ({@link ReviewQuizScores}).
 */
public record ReviewQuiz(String roadmapId, int validatedCourses, List<QuizQuestion> questions,
                         boolean countsTowardsExam, List<Theme> courses, int minValidatedCourses,
                         int reviewThresholdPercent) {

    public record QuizQuestion(String id, String courseId, String courseTitle, ExamResponse.QuestionView question) {
    }

    /**
     * Thème (cours) du quiz : {@code examScorePercent} null = validé sans tentative d'examen. Story #163 :
     * {@code quizScorePercent} = taux de réussite des {@code quizAnswers} dernières réponses au quiz mixte (null si
     * aucune), {@code weightingScorePercent} = score retenu pour la pondération ({@link ReviewQuizPlan#weightingScore}).
     */
    public record Theme(String courseId, String courseTitle, Integer examScorePercent, int questions,
                        Integer quizScorePercent, int quizAnswers, int weightingScorePercent) {

        /** Sans réponse au quiz : pondération = score d'examen (ou {@code defaultScore}). */
        public Theme(String courseId, String courseTitle, Integer examScorePercent, int questions) {
            this(courseId, courseTitle, examScorePercent, questions, null, 0,
                    examScorePercent == null ? ExamService.PASS_THRESHOLD_PERCENT : examScorePercent);
        }
    }
}
