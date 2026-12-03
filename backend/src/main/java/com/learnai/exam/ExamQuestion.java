package com.learnai.exam;

import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Question de la banque d'examen d'un cours, stockée en base (collection {@code exam_questions}) : c'est CETTE
 * collection que lisent les routes d'examen ({@link ExamBank}). Elle est écrite au démarrage par
 * {@link ExamBankSeeder} depuis les fichiers relus {@code resources/exams/<courseId>.json} ({@link ExamCatalog}).
 * {@code id} = {@link #idOf} ({@code courseId:questionId}) ; {@code position} = ordre de la question dans le fichier.
 */
@Document(collection = "exam_questions")
@CompoundIndex(name = "ix_exam_questions_course_position", def = "{'courseId': 1, 'position': 1}")
public record ExamQuestion(@Id String id, String courseId, String questionId, int position,
                           ExamDefinition.QuestionType type, String prompt, List<ExamDefinition.Option> options,
                           String correctOptionId, List<String> acceptedAnswers, String explanation,
                           Integer section) {

    public ExamQuestion {
        options = options == null ? List.of() : List.copyOf(options);
        acceptedAnswers = acceptedAnswers == null ? List.of() : List.copyOf(acceptedAnswers);
    }

    public static String idOf(String courseId, String questionId) {
        return courseId + ":" + questionId;
    }

    /** Document d'une question du fichier d'examen (calcul pur). */
    public static ExamQuestion of(String courseId, int position, ExamDefinition.Question q) {
        return new ExamQuestion(idOf(courseId, q.id()), courseId, q.id(), position, q.type(), q.prompt(),
                q.options(), q.correctOptionId(), q.acceptedAnswers(), q.explanation(), q.section());
    }

    /** Documents de toute la banque d'un examen, dans l'ordre du fichier (calcul pur). */
    public static List<ExamQuestion> bankOf(ExamDefinition exam) {
        List<ExamDefinition.Question> questions = exam.questions();
        return java.util.stream.IntStream.range(0, questions.size())
                .mapToObj(i -> of(exam.courseId(), i, questions.get(i))).toList();
    }

    /** Question du modèle d'examen. */
    public ExamDefinition.Question toQuestion() {
        return new ExamDefinition.Question(questionId, prompt, options, correctOptionId, explanation, type,
                acceptedAnswers, section);
    }
}
