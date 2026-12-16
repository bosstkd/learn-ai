package com.learnai.progress;

import java.time.Instant;

/**
 * Story #251 : réussite de l'exercice de code d'un cours enregistrée dans {@link CourseProgress}.
 * {@code newlyRecorded} = écrite par CET appel (false : déjà enregistrée, rien réécrit) ; {@code passedAt} = date de
 * la PREMIÈRE réussite ; {@code validation} = validation du cours faite par cet appel (null si le cours était déjà
 * validé ou si la réussite était déjà enregistrée).
 */
public record ExercisePass(String courseId, String exerciseId, boolean newlyRecorded, Instant passedAt,
                           CourseValidation validation) {
}
