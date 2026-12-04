package com.learnai.progress;

import com.learnai.roadmap.Status;
import java.util.List;

/**
 * Réponse de {@code PUT /api/progress/{courseId}} : statut du cours sur la roadmap après l'appel, {@code started}
 * = cet appel a commencé le cours (la roadmap est à recharger), dernière section ouverte et sections lues
 * (numéros croissants), nombre de sections, {@code allSectionsRead} (l'examen est alors accessible).
 */
public record CourseResume(String courseId, Status status, boolean started, int lastSection,
                           List<Integer> readSections, int totalSections, boolean allSectionsRead) {
}
