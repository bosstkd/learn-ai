package com.learnai.progress;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

/** Progression d'un apprenant sur un cours (au plus un document par couple utilisateur/cours). */
@Document(collection = "course_progress")
@CompoundIndex(name = "uk_progress_user_course", def = "{'userId': 1, 'courseId': 1}", unique = true)
public class CourseProgress {

    @Id
    private String id;

    private String userId;

    private String courseId;

    private ProgressStatus status;

    private Instant updatedAt;

    protected CourseProgress() {
    }

    public CourseProgress(String userId, String courseId, ProgressStatus status, Instant updatedAt) {
        this.userId = userId;
        this.courseId = courseId;
        this.status = status;
        this.updatedAt = updatedAt;
    }

    public String getId() {
        return id;
    }

    public String getUserId() {
        return userId;
    }

    public String getCourseId() {
        return courseId;
    }

    public ProgressStatus getStatus() {
        return status;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
