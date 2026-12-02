package com.learnai.progress;

import com.learnai.roadmap.Status;

/**
 * Réponse de {@code POST /api/courses/{courseId}/start} : statut du cours sur la roadmap après l'appel et
 * {@code started} = {@code true} si cet appel a enregistré le début du cours (la roadmap est à recharger).
 */
public record CourseStart(String courseId, Status status, boolean started) {
}
