package com.learnai.exam;

import java.time.Instant;
import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.PersistenceCreator;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Tentative d'examen conservée (collection {@code exam_attempts}, une par envoi corrigé, réussi ou non) : base de
 * l'historique des scores, des statistiques et de la répétition espacée ({@link ExamHistory}).
 * {@code missedQuestionIds} : questions ratées, reposées en premier à la tentative suivante.
 * {@code questionIds} : questions posées (tirage dans la banque, story #88) ; {@code null} pour une tentative
 * antérieure à la banque de questions (on ne sait alors que les questions ratées).
 * {@code answers} (story #113) : réponses DONNÉES, dans l'ordre de présentation (identifiant d'option ou texte tapé),
 * pour réafficher la correction côté serveur ({@code GET /api/exams/{id}/attempts/latest}) ; {@code null} pour une
 * tentative antérieure. Liste plutôt que dictionnaire : un identifiant de question ne devient jamais une clé MongoDB.
 * {@code askedQuestions} (story #64) : COPIE FIGÉE des questions posées, telles qu'elles étaient à la correction
 * (format fichier, variante française comprise) : la correction réaffichée d'une tentative passée ne change pas quand
 * un administrateur modifie ou retire ensuite ces questions (cours publié) ; {@code null} pour une tentative antérieure
 * (correction relue dans la banque actuelle).
 */
@Document(collection = "exam_attempts")
@CompoundIndex(name = "ix_exam_attempts_user_course_date", def = "{'userId': 1, 'courseId': 1, 'attemptedAt': -1}")
public record ExamAttempt(@Id String id, String userId, String courseId, Instant attemptedAt, int correct, int total,
                          int scorePercent, boolean passed, List<String> missedQuestionIds,
                          List<String> questionIds, List<GivenAnswer> answers,
                          List<ExamAdminRequests.AdminQuestion> askedQuestions) {

    /** Réponse donnée à une question de la tentative. */
    public record GivenAnswer(String questionId, String answer) {
    }

    @PersistenceCreator
    public ExamAttempt {
    }

    /** Tentative sans la liste des questions posées (format antérieur à la banque de questions). */
    public ExamAttempt(String id, String userId, String courseId, Instant attemptedAt, int correct, int total,
                       int scorePercent, boolean passed, List<String> missedQuestionIds) {
        this(id, userId, courseId, attemptedAt, correct, total, scorePercent, passed, missedQuestionIds, null);
    }

    /** Tentative sans les réponses données (format antérieur à la story #113). */
    public ExamAttempt(String id, String userId, String courseId, Instant attemptedAt, int correct, int total,
                       int scorePercent, boolean passed, List<String> missedQuestionIds, List<String> questionIds) {
        this(id, userId, courseId, attemptedAt, correct, total, scorePercent, passed, missedQuestionIds, questionIds,
                null);
    }

    /** Tentative sans copie figée des questions posées (format antérieur à la story #64). */
    public ExamAttempt(String id, String userId, String courseId, Instant attemptedAt, int correct, int total,
                       int scorePercent, boolean passed, List<String> missedQuestionIds, List<String> questionIds,
                       List<GivenAnswer> answers) {
        this(id, userId, courseId, attemptedAt, correct, total, scorePercent, passed, missedQuestionIds, questionIds,
                answers, null);
    }

    /** Questions posées telles qu'à la correction (story #64), dans l'ordre enregistré ; vide si non conservées. */
    public List<ExamDefinition.Question> questionsAsAsked() {
        return askedQuestions == null ? List.of()
                : askedQuestions.stream().map(q -> q.toQuestion(q.id())).toList();
    }

    /** Réponses données, par identifiant de question (vide si inconnues). */
    public java.util.Map<String, String> answersById() {
        java.util.Map<String, String> byId = new java.util.LinkedHashMap<>();
        if (answers != null) {
            answers.forEach(a -> byId.putIfAbsent(a.questionId(), a.answer()));
        }
        return byId;
    }

    /**
     * Même tentative, identifiants de questions traduits (pur, story #100) : une question RENOMMÉE depuis la
     * tentative (ancien identifiant déclaré dans {@code formerIds}) y figure sous son identifiant actuel ; les autres
     * identifiants sont inchangés. Rien n'est réécrit en base : la traduction est faite à chaque lecture.
     *
     * @param currentIdByFormerId identifiant actuel, par ancien identifiant
     */
    public ExamAttempt withCurrentIds(java.util.Map<String, String> currentIdByFormerId) {
        if (currentIdByFormerId.isEmpty()) {
            return this;
        }
        return new ExamAttempt(id, userId, courseId, attemptedAt, correct, total, scorePercent, passed,
                translated(missedQuestionIds, currentIdByFormerId), translated(questionIds, currentIdByFormerId),
                answers == null ? null : answers.stream().map(a -> new GivenAnswer(
                        currentIdByFormerId.getOrDefault(a.questionId(), a.questionId()), a.answer())).toList(),
                askedQuestions);
    }

    private static List<String> translated(List<String> ids, java.util.Map<String, String> currentIdByFormerId) {
        return ids == null ? null : ids.stream().map(i -> currentIdByFormerId.getOrDefault(i, i)).distinct().toList();
    }
}
