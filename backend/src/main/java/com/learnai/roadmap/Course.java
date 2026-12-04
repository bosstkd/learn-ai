package com.learnai.roadmap;

import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Transient;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Cours d'une étape. Identifiant = slug stable, référencé par la progression des apprenants.
 * {@code roadmapId} est dénormalisé pour charger tous les cours d'une roadmap en une requête.
 * La durée ({@link CourseDuration} : lecture + pratique + examen) n'est pas stockée : elle est calculée par les
 * sources {@link CourseDurations} et renseignée par {@link RoadmapCatalog} ({@link #withDuration}).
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

    @Transient
    private CourseDuration duration = CourseDuration.NONE;

    protected Course() {
    }

    public Course(String id, String roadmapId, String stepId, int order, String title, String summary) {
        this(id, roadmapId, stepId, order, title, summary, 0);
    }

    /** {@code readingMinutes} : durée de lecture seule (tests). */
    public Course(String id, String roadmapId, String stepId, int order, String title, String summary,
                  int readingMinutes) {
        this(id, roadmapId, stepId, order, title, summary, CourseDuration.content(readingMinutes, 0));
    }

    public Course(String id, String roadmapId, String stepId, int order, String title, String summary,
                  CourseDuration duration) {
        this.id = id;
        this.roadmapId = roadmapId;
        this.stepId = stepId;
        this.order = order;
        this.title = title;
        this.summary = summary;
        this.duration = duration == null ? CourseDuration.NONE : duration;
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

    /** Durée estimée totale (lecture + pratique + examen). */
    public int getDurationMinutes() {
        return getDuration().totalMinutes();
    }

    public CourseDuration getDuration() {
        return duration == null ? CourseDuration.NONE : duration; // null : document lu par Spring Data
    }

    /** Copie du cours avec sa durée calculée. */
    public Course withDuration(CourseDuration value) {
        return getDuration().equals(value) ? this : new Course(id, roadmapId, stepId, order, title, summary, value);
    }
}
