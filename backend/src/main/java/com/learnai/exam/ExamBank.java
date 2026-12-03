package com.learnai.exam;

import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Banque de questions d'examen lue EN BASE (collection {@code exam_questions}, 1 requête indexée par appel) : source
 * des routes {@code /api/exams/**} ({@link ExamService}). Un cours sans question en base n'a pas d'examen (404).
 */
@Component
public class ExamBank {

    private final ExamQuestionRepository questions;

    public ExamBank(ExamQuestionRepository questions) {
        this.questions = questions;
    }

    /** Examen du cours reconstitué depuis la base, ou vide si aucune question n'y est enregistrée. */
    public Optional<ExamDefinition> find(String courseId) {
        List<ExamDefinition.Question> bank = questions.findByCourseIdOrderByPositionAsc(courseId).stream()
                .map(ExamQuestion::toQuestion).toList();
        return bank.isEmpty() ? Optional.empty() : Optional.of(new ExamDefinition(courseId, bank));
    }
}
