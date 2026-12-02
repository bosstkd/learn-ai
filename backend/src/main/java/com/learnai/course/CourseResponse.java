package com.learnai.course;

import com.learnai.roadmap.Status;
import java.util.List;

/**
 * Cours accessible à l'apprenant.
 * {@code durationMinutes} : durée estimée du cours (roadmap) ; {@code readingMinutes} : somme des temps de
 * lecture des sections ; {@code sections} vide si le contenu n'est pas encore rédigé.
 */
public record CourseResponse(String id, String stepId, String stepTitle, int order, String title, String summary,
                             int durationMinutes, Status status, int readingMinutes, List<CourseSection> sections) {
}
