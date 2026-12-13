package com.learnai.quiz;

import java.time.Instant;
import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Story #48 : quiz de rappel HEBDOMADAIRE d'un apprenant pour une roadmap et une semaine (collection
 * {@value #COLLECTION}, {@code _id} = {@link #key}). Créé au premier affichage de la semaine (lundi, fuseau de
 * l'apprenant) puis FIGÉ : {@code items} = questions tirées (module, cours, question, ordre des options),
 * {@code answers} = réponses (une par question, jamais remplacée), {@code completedAt} + {@code modules} = scores
 * par module posés une seule fois quand toutes les questions sont répondues.
 */
@Document(collection = WeeklyQuiz.COLLECTION)
@CompoundIndex(name = "ix_weekly_quizzes_user_week", def = "{'userId': 1, 'weekStart': -1}")
public record WeeklyQuiz(@Id String id, String userId, String roadmapId, String weekStart, String zone,
                         Instant createdAt, List<Item> items, List<Answer> answers, Instant completedAt,
                         List<ModuleScore> modules) {

    public static final String COLLECTION = "weekly_quizzes";

    public static String key(String userId, String roadmapId, String weekStart) {
        return userId + "|" + roadmapId + "|" + weekStart;
    }

    /** Question tirée : {@code key} = {@code courseId:questionId}, {@code optionIds} = ordre d'affichage. */
    public record Item(String key, String stepId, String courseId, String questionId, List<String> optionIds) {
    }

    /** Réponse donnée à la question {@code key}. */
    public record Answer(String key, String answer, boolean correct, Instant answeredAt) {
    }

    /** Score d'un module ; {@code needsReview} = sous le seuil => {@code requeuedCards} flashcards remises en révision. */
    public record ModuleScore(String stepId, int correct, int total, int percent, boolean needsReview,
                              int requeuedCards) {
    }

    List<Item> itemsOrEmpty() {
        return items == null ? List.of() : items;
    }

    List<Answer> answersOrEmpty() {
        return answers == null ? List.of() : answers;
    }
}
