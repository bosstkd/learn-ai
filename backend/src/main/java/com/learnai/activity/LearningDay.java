package com.learnai.activity;

import java.time.Instant;
import java.util.Set;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Jour d'apprentissage d'un apprenant (story #29, collection {@code learning_days}) : un document par apprenant et
 * par jour CIVIL de son fuseau ({@code day} = {@code AAAA-MM-JJ}), créé par la première action d'apprentissage du
 * jour ({@link LearningActivity#record}) puis complété ({@code events} incrémenté, {@code kinds} cumulés,
 * {@code lastAt}). Base de la série de jours consécutifs ({@link LearningStreak}) ; jamais supprimé.
 */
@Document(collection = LearningDay.COLLECTION)
@CompoundIndex(name = "ix_learning_days_user_day", def = "{'userId': 1, 'day': -1}")
public record LearningDay(@Id String id, String userId, String day, int events, Set<ActivityKind> kinds,
                          Instant firstAt, Instant lastAt) {

    public static final String COLLECTION = "learning_days";

    public static String key(String userId, String day) {
        return userId + "|" + day;
    }
}
