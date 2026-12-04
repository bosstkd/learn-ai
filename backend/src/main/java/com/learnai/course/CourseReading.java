package com.learnai.course;

import java.time.Instant;
import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Sections d'un cours lues par un apprenant (story #22 ; collection {@code course_section_reads}, {@code _id} =
 * {@link #key(String, String)}). {@code readSections} = numéros ({@link CourseSection#order()}) des sections
 * affichées au moins une fois, ajoutés par {@code $addToSet} (jamais retirés). L'examen n'est servi que lorsque
 * toutes les sections du cours y figurent ({@link CourseReadingService#requireAllRead}).
 */
@Document(collection = "course_section_reads")
public record CourseReading(@Id String id, String userId, String courseId, List<Integer> readSections,
                            Instant updatedAt) {

    public static String key(String userId, String courseId) {
        return userId + "|" + courseId;
    }
}
