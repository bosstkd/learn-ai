package com.learnai.exercise;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Résultats d'un apprenant à l'exercice de code d'un cours (story #61), collection {@code code_exercise_results},
 * {@code _id} = {@code userId|courseId} : meilleur score (tests passés / total), dernier score, dernier code (repris
 * à l'ouverture de l'exercice) et nombre d'exécutions. Le score ne valide pas le cours (exercice d'entraînement noté).
 */
@Document("code_exercise_results")
public record CodeExerciseResult(@Id String id, String userId, String courseId, String exerciseId, int bestPassed,
                                 int bestTotal, Instant bestAt, int lastPassed, int lastTotal, Instant lastAt,
                                 String lastCode, int runs) {

    public static String key(String userId, String courseId) {
        return userId + "|" + courseId;
    }

    /** Résultat après une nouvelle exécution : meilleur score gardé s'il est au moins aussi bon (en proportion). Pur. */
    public static CodeExerciseResult next(CodeExerciseResult previous, String userId, String courseId,
                                          String exerciseId, int passed, int total, String code, Instant at) {
        boolean better = previous == null || !exerciseId.equals(previous.exerciseId())
                || (long) passed * previous.bestTotal() > (long) previous.bestPassed() * total
                || previous.bestTotal() == 0;
        int runs = previous == null || !exerciseId.equals(previous.exerciseId()) ? 1 : previous.runs() + 1;
        return new CodeExerciseResult(key(userId, courseId), userId, courseId, exerciseId,
                better ? passed : previous.bestPassed(), better ? total : previous.bestTotal(),
                better ? at : previous.bestAt(), passed, total, at, code, runs);
    }
}
