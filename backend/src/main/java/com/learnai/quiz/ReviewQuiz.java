package com.learnai.quiz;

import com.learnai.exam.ExamResponse;
import java.util.List;

/**
 * Story #140 : quiz de révision MIXTE : questions des examens de TOUS les cours validés de la roadmap, ALTERNÉES
 * d'un cours à l'autre (pratique entrelacée). Ne compte ni pour un examen ni pour la répétition espacée
 * ({@code countsTowardsExam} = false). {@code id} d'une question = {@code courseId:questionId}.
 */
public record ReviewQuiz(String roadmapId, int validatedCourses, List<QuizQuestion> questions,
                         boolean countsTowardsExam) {

    public record QuizQuestion(String id, String courseId, String courseTitle, ExamResponse.QuestionView question) {
    }
}
