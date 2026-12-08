package com.learnai.activity;

import java.time.Instant;
import java.util.Set;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.PersistenceCreator;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Jour d'apprentissage d'un apprenant (story #29, collection {@code learning_days}) : un document par apprenant et
 * par jour CIVIL de son fuseau ({@code day} = {@code AAAA-MM-JJ}), créé par la première action d'apprentissage du
 * jour ({@link LearningActivity#record}) puis complété ({@code events} incrémenté, {@code kinds} cumulés,
 * {@code lastAt}). Base de la série de jours consécutifs ({@link LearningStreak}) ; jamais supprimé.
 * {@code rebuilt} (story #113) : jour CRÉÉ par une reconstitution à partir des traces des actions
 * ({@link LearningDaysRebuild} : migrations 012/013, réparation au démarrage), et non par une action en direct :
 * l'activité autour de ce jour peut être incomplète ({@code null} = créé en direct).
 */
@Document(collection = LearningDay.COLLECTION)
@CompoundIndex(name = "ix_learning_days_user_day", def = "{'userId': 1, 'day': -1}")
public record LearningDay(@Id String id, String userId, String day, int events, Set<ActivityKind> kinds,
                          Instant firstAt, Instant lastAt, Boolean rebuilt) {

    public static final String COLLECTION = "learning_days";

    @PersistenceCreator
    public LearningDay {
    }

    /** Jour créé en direct (non reconstitué). */
    public LearningDay(String id, String userId, String day, int events, Set<ActivityKind> kinds, Instant firstAt,
                       Instant lastAt) {
        this(id, userId, day, events, kinds, firstAt, lastAt, null);
    }

    public static String key(String userId, String day) {
        return userId + "|" + day;
    }
}
