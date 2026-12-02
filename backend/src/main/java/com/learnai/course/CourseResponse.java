package com.learnai.course;

import com.learnai.roadmap.Status;
import java.util.List;

/**
 * Cours accessible à l'apprenant.
 * {@code durationMinutes} : durée estimée du cours, calculée à partir de son contenu (somme des temps de lecture
 * des sections, même valeur que dans la roadmap) ; {@code sections} vide si le contenu n'est pas encore rédigé.
 */
public record CourseResponse(String id, String stepId, String stepTitle, int order, String title, String summary,
                             int durationMinutes, Status status, List<CourseSection> sections) {
}
