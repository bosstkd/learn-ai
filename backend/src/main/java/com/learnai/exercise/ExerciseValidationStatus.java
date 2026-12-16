package com.learnai.exercise;

import java.time.Instant;

/**
 * Story #251 : bouton « Validate » de l'exercice ({@code CodeExerciseView.validation}) : {@code testCount} = nombre
 * de tests cachés (0 => pas de bouton, fonctionnement de #61 inchangé ; ni nom ni code) ; {@code runnerAvailable} =
 * service d'exécution joignable (sinon bouton désactivé avec un message) ; {@code passedAt} = réussite déjà
 * enregistrée (null sinon).
 */
public record ExerciseValidationStatus(boolean available, int testCount, boolean runnerAvailable, Instant passedAt) {
}
