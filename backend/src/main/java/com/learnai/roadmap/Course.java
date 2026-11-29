package com.learnai.roadmap;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Cours d'une étape. Identifiant = slug stable, référencé par la progression des apprenants.
 * {@code roadmapId} est dénormalisé pour charger tous les cours d'une roadmap en une requête.
 */
@Document(collection = "courses")
@CompoundIndex(name = "ix_courses_roadmap_step_order", def = "{'roadmapId': 1, 'stepId': 1, 'order': 1}")
public class Course {

    @Id
    private String id;

    private String roadmapId;

    private String stepId;

    /** Position du cours dans son étape (1, 2, 3...). */
    private int order;

    private String title;

    private String summary;

    private int durationMinutes;

    protected Course() {
    }

    public Course(String id, String roadmapId, String stepId, int order, String title, String summary,
                  int durationMinutes) {
        this.id = id;
        this.roadmapId = roadmapId;
        this.stepId = stepId;
        this.order = order;
        this.title = title;
        this.summary = summary;
        this.durationMinutes = durationMinutes;
    }

    public String getId() {
        return id;
    }

    public String getRoadmapId() {
        return roadmapId;
    }

    public String getStepId() {
        return stepId;
    }

    public int getOrder() {
        return order;
    }

    public String getTitle() {
        return title;
    }

    public String getSummary() {
        return summary;
    }

    public int getDurationMinutes() {
        return durationMinutes;
    }
}
