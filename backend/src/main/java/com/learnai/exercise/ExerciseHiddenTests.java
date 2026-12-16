package com.learnai.exercise;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Story #249 : tests CACHÉS de l'exercice de code d'un cours, collection {@code code_exercise_hidden_tests},
 * {@code _id} = identifiant du cours (au plus un exercice par cours), {@code exerciseId} = exercice auquel ils
 * s'appliquent (exercice remplacé dans les fichiers => tests ignorés, voir {@link ExerciseHiddenTestsStore}).
 * Écrits SEULEMENT par l'administration ({@link HiddenTestsAdminService}) ; liste vide posée pour chaque exercice
 * livré par la migration {@code 017-exercise-hidden-tests}.
 */
@Document(ExerciseHiddenTests.COLLECTION)
public record ExerciseHiddenTests(@Id String courseId, String exerciseId, List<CodeExercise.HiddenTest> hiddenTests,
                                  Instant updatedAt, String updatedBy) {

    public static final String COLLECTION = "code_exercise_hidden_tests";

    public ExerciseHiddenTests {
        hiddenTests = hiddenTests == null ? List.of() : List.copyOf(hiddenTests);
    }

    /**
     * Empreinte (SHA-256 hex) d'une liste de tests cachés : contrôle de concurrence de l'écran d'administration
     * (la liste a changé depuis sa lecture => 409). Pur.
     */
    public static String fingerprint(String exerciseId, List<CodeExercise.HiddenTest> tests) {
        StringBuilder text = new StringBuilder(String.valueOf(exerciseId)).append('\n');
        for (CodeExercise.HiddenTest test : tests == null ? List.<CodeExercise.HiddenTest>of() : tests) {
            text.append(test.name()).append('\u0000')
                    .append(test.label() == null ? "" : test.label().en()).append('\u0000')
                    .append(test.label() == null || test.label().fr() == null ? "" : test.label().fr())
                    .append('\u0000').append(test.code()).append('\u0001');
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
