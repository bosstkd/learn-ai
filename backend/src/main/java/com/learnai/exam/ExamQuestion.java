package com.learnai.exam;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Question de la banque d'examen d'un cours, stockée en base (collection {@code exam_questions}) : c'est CETTE
 * collection qui fait foi (routes d'examen, durées, flashcards : {@link ExamBank}). Elle est importée au démarrage
 * par {@link ExamBankSeeder} depuis les fichiers relus {@code resources/exams/<courseId>.json} ({@link ExamCatalog}).
 * {@code id} = {@link #idOf} ({@code courseId:questionId}) ; {@code position} = ordre de la question dans le fichier.
 * Story #99 : {@code formerIds} = anciens identifiants (renommage, flashcards) ; {@code sourceSha256} = empreinte
 * ({@link #fingerprint}) de la version du FICHIER importée ({@code null} = question saisie en base, ou importée
 * avant la story #99). Une question modifiée directement en base garde son {@code sourceSha256} : l'import ne la
 * remplace que si le fichier change à son tour.
 */
@Document(collection = "exam_questions")
@CompoundIndex(name = "ix_exam_questions_course_position", def = "{'courseId': 1, 'position': 1}")
public record ExamQuestion(@Id String id, String courseId, String questionId, int position,
                           ExamDefinition.QuestionType type, String prompt, List<ExamDefinition.Option> options,
                           String correctOptionId, List<String> acceptedAnswers, String explanation,
                           Integer section, List<String> formerIds, String sourceSha256) {

    public ExamQuestion {
        options = options == null ? List.of() : List.copyOf(options);
        acceptedAnswers = acceptedAnswers == null ? List.of() : List.copyOf(acceptedAnswers);
        formerIds = formerIds == null ? List.of() : List.copyOf(formerIds);
    }

    /** Question sans ancien identifiant ni empreinte de fichier (saisie en base). */
    public ExamQuestion(String id, String courseId, String questionId, int position,
                        ExamDefinition.QuestionType type, String prompt, List<ExamDefinition.Option> options,
                        String correctOptionId, List<String> acceptedAnswers, String explanation, Integer section) {
        this(id, courseId, questionId, position, type, prompt, options, correctOptionId, acceptedAnswers,
                explanation, section, List.of(), null);
    }

    public static String idOf(String courseId, String questionId) {
        return courseId + ":" + questionId;
    }

    /** Document d'une question du fichier d'examen, empreinte du fichier comprise (calcul pur). */
    public static ExamQuestion of(String courseId, int position, ExamDefinition.Question q) {
        ExamQuestion content = new ExamQuestion(idOf(courseId, q.id()), courseId, q.id(), position, q.type(),
                q.prompt(), q.options(), q.correctOptionId(), q.acceptedAnswers(), q.explanation(), q.section(),
                q.formerIds(), null);
        return content.withSource(content.fingerprint());
    }

    /** Même question, avec l'empreinte de fichier {@code sha256}. */
    public ExamQuestion withSource(String sha256) {
        return new ExamQuestion(id, courseId, questionId, position, type, prompt, options, correctOptionId,
                acceptedAnswers, explanation, section, formerIds, sha256);
    }

    /** Empreinte SHA-256 (hex) du CONTENU de la question (tout sauf {@code sourceSha256}), pur et déterministe. */
    public String fingerprint() {
        String canonical = String.join("\u0000", id, courseId, questionId, String.valueOf(position),
                String.valueOf(type), String.valueOf(prompt), String.valueOf(options),
                String.valueOf(correctOptionId), String.valueOf(acceptedAnswers), String.valueOf(explanation),
                String.valueOf(section), String.valueOf(formerIds));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Modifiée en base depuis son import (contenu différent de la version du fichier importée). */
    public boolean editedInDatabase() {
        return sourceSha256 != null && !sourceSha256.equals(fingerprint());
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
                acceptedAnswers, section, formerIds);
    }
}
