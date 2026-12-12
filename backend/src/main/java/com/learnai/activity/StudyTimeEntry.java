package com.learnai.activity;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Story #63 : temps d'apprentissage cumulé d'un apprenant pour un jour (date civile de SON fuseau), une origine, un
 * cours et une section (collection {@code study_time}, {@code _id} = {@link #key}) ; {@code seconds} augmenté par
 * {@code $inc} (upsert atomique). {@code courseId} null pour une séance de révision (plusieurs cours),
 * {@code section} null hors lecture.
 */
@Document(collection = StudyTimeEntry.COLLECTION)
@CompoundIndex(name = "ix_study_time_user_day", def = "{'userId': 1, 'day': 1}")
public record StudyTimeEntry(@Id String id, String userId, String day, StudySource source, String courseId,
                             Integer section, long seconds, Instant updatedAt) {

    public static final String COLLECTION = "study_time";

    /** {@code userId|jour|origine|cours|section} ({@code -} pour une valeur absente). */
    public static String key(String userId, String day, StudySource source, String courseId, Integer section) {
        return userId + "|" + day + "|" + source + "|" + (courseId == null ? "-" : courseId) + "|"
                + (section == null ? "-" : section);
    }
}
