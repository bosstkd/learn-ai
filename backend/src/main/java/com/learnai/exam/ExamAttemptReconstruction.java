package com.learnai.exam;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * Story #157 : questions d'une tentative ANTÉRIEURE à la copie figée (story #64, {@code askedQuestions} absent),
 * reconstituées au plus près (pur). Pour chaque question posée : la dernière version du journal
 * {@code exam_question_revisions} constatée AU PLUS TARD à la tentative ({@code recordedAt <= attemptedAt}) ; à défaut,
 * la question actuelle de la banque (suivie par {@code formerIds}) ; absente des deux = omise. Approximation : une
 * modification faite directement en base n'est datée qu'à sa constatation (balayage du journal, story #103), une version
 * jamais journalisée (avant la story #101) n'est pas connue.
 */
public final class ExamAttemptReconstruction {

    /** Origine des questions d'une correction réaffichée. */
    public enum Source {
        /** Copie figée enregistrée avec la tentative : exacte. */
        FROZEN,
        /** Au moins une question tirée du journal des versions : approchée. */
        JOURNAL,
        /** Banque actuelle seulement (aucune version journalisée avant la tentative). */
        CURRENT_BANK
    }

    /** Tentative complétée de ses questions reconstituées, et leur origine. */
    public record Result(ExamAttempt attempt, Source source) {
    }

    private ExamAttemptReconstruction() {
    }

    /** Clé de journal ({@code courseId:questionId}) des questions posées par la tentative. */
    public static List<String> questionKeys(ExamAttempt attempt) {
        return askedIds(attempt).stream().map(id -> attempt.courseId() + ":" + id).toList();
    }

    /**
     * @param attempt   tentative enregistrée (identifiants d'alors)
     * @param exam      banque actuelle
     * @param revisions versions journalisées des questions posées (ordre indifférent)
     */
    public static Result reconstruct(ExamAttempt attempt, ExamDefinition exam,
                                     Collection<ExamQuestionRevision> revisions) {
        if (attempt.askedQuestions() != null) {
            return new Result(attempt, Source.FROZEN);
        }
        Map<String, String> currentIds = exam.currentIdsByFormerId();
        Map<String, ExamDefinition.Question> bank = new java.util.HashMap<>();
        exam.questions().forEach(q -> bank.put(q.id(), q));
        List<ExamAdminRequests.AdminQuestion> asked = new ArrayList<>();
        boolean fromJournal = false;
        for (String id : askedIds(attempt)) {
            ExamQuestionRevision version = versionAt(revisions, attempt.courseId() + ":" + id, attempt.attemptedAt());
            ExamDefinition.Question question;
            if (version != null) {
                question = version.content().toQuestion();
                fromJournal = true;
            } else {
                question = bank.get(currentIds.getOrDefault(id, id));
            }
            if (question != null) {
                asked.add(withId(ExamAdminRequests.AdminQuestion.of(question), id));
            }
        }
        ExamAttempt completed = new ExamAttempt(attempt.id(), attempt.userId(), attempt.courseId(),
                attempt.attemptedAt(), attempt.correct(), attempt.total(), attempt.scorePercent(), attempt.passed(),
                attempt.missedQuestionIds(), attempt.questionIds(), attempt.answers(), List.copyOf(asked));
        return new Result(completed, fromJournal ? Source.JOURNAL : Source.CURRENT_BANK);
    }

    /** Dernière version de {@code key} constatée au plus tard à {@code at} (null si aucune). */
    static ExamQuestionRevision versionAt(Collection<ExamQuestionRevision> revisions, String key, Instant at) {
        ExamQuestionRevision best = null;
        for (ExamQuestionRevision r : revisions) {
            if (!key.equals(r.questionKey()) || r.recordedAt() == null || r.content() == null
                    || (at != null && r.recordedAt().isAfter(at))) {
                continue;
            }
            if (best == null || r.recordedAt().isAfter(best.recordedAt())) {
                best = r;
            }
        }
        return best;
    }

    private static List<String> askedIds(ExamAttempt attempt) {
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        if (attempt.questionIds() != null) {
            ids.addAll(attempt.questionIds());
        }
        ids.addAll(attempt.answersById().keySet());
        return List.copyOf(ids);
    }

    private static ExamAdminRequests.AdminQuestion withId(ExamAdminRequests.AdminQuestion q, String id) {
        return new ExamAdminRequests.AdminQuestion(id, q.type(), q.prompt(), q.options(), q.correctOptionId(),
                q.acceptedAnswers(), q.explanation(), q.section(), q.formerIds(), q.fr());
    }
}
