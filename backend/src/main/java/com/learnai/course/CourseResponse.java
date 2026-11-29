package com.learnai.course;

import com.learnai.roadmap.Status;

/** Cours accessible à l'apprenant (le contenu pédagogique et l'examen seront ajoutés par leurs propres stories). */
public record CourseResponse(String id, String stepId, String stepTitle, int order, String title, String summary,
                             int durationMinutes, Status status) {
}
