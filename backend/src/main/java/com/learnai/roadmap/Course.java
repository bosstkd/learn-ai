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

    /**
     * Story #30 : cours publié ? {@code null} (cours des fichiers, document ancien) = publié. Un cours NON publié est
     * invisible pour les apprenants ({@link RoadmapCatalog} ne le charge pas) ; seule l'administration le voit.
     */
    private Boolean published;

    /** Story #30 : cours créé depuis l'administration (absent des fichiers de roadmap). */
    private boolean createdOnline;

    /**
     * Story #30 : cours créé ou modifié depuis l'administration : la base fait foi, le chargement des fichiers
     * ({@link RoadmapSeeder}) ne le remplace ni ne le supprime plus.
     */
    private boolean editedOnline;

    /**
     * Story #114 : empreinte ({@link FileVersions#course}) de la version du fichier de roadmap écrite par le seeder, ou
     * sur laquelle s'appuie la modification en ligne ; {@code null} : cours créé en ligne, ou document ancien.
     */
    private String fileSha256;

    /**
     * Story #114 : version PLUS RÉCENTE du fichier, ignorée parce que le cours est géré en ligne ({@code null} :
     * aucune) ; signalée à l'administration, qui peut rendre la main au fichier.
     */
    private String pendingFileSha256;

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

    /** Cours géré depuis l'administration (story #30). */
    public static Course online(String id, String roadmapId, String stepId, int order, String title, String summary,
                                boolean published, boolean createdOnline) {
        Course course = new Course(id, roadmapId, stepId, order, title, summary);
        course.published = published;
        course.createdOnline = createdOnline;
        course.editedOnline = true;
        return course;
    }

    /** Cours écrit par le seeder d'après son fichier ({@code fileSha256} : {@link FileVersions#course}). */
    public static Course fromFile(String id, String roadmapId, String stepId, int order, String title, String summary,
                                  String fileSha256) {
        Course course = new Course(id, roadmapId, stepId, order, title, summary);
        course.fileSha256 = fileSha256;
        return course;
    }

    /** Ce cours (nouvellement construit) reprend le suivi de fichier de {@code previous} (story #114). */
    public Course keepingFileVersions(Course previous) {
        if (previous != null) {
            this.fileSha256 = previous.fileSha256;
            this.pendingFileSha256 = previous.pendingFileSha256;
        }
        return this;
    }

    /** Même cours à un autre rang dans son étape. */
    public Course withOrder(int newOrder) {
        Course copy = copy();
        copy.order = newOrder;
        return copy;
    }

    /** Story #115 : même cours avec ce suivi de fichier ({@link FileVersions#track}). */
    public Course withFileTracking(FileVersions.Tracking tracking) {
        Course copy = copy();
        copy.fileSha256 = tracking.fileSha256();
        copy.pendingFileSha256 = tracking.pendingFileSha256();
        return copy;
    }

    /** Même cours avec une version de fichier en attente ({@code null} = aucune). */
    public Course withPendingFileVersion(String pending) {
        Course copy = copy();
        copy.pendingFileSha256 = pending;
        return copy;
    }

    /**
     * Story #114 : rendu aux fichiers livrés : plus géré en ligne (publié comme tout cours des fichiers) ; le seeder
     * le réécrit ensuite d'après son fichier.
     */
    public Course revertedToFile() {
        Course copy = copy();
        copy.editedOnline = false;
        copy.published = null;
        copy.pendingFileSha256 = null;
        return copy;
    }

    public String getFileSha256() {
        return fileSha256;
    }

    public String getPendingFileSha256() {
        return pendingFileSha256;
    }

    private Course copy() {
        Course copy = new Course(id, roadmapId, stepId, order, title, summary, duration);
        copy.published = published;
        copy.createdOnline = createdOnline;
        copy.editedOnline = editedOnline;
        copy.fileSha256 = fileSha256;
        copy.pendingFileSha256 = pendingFileSha256;
        return copy;
    }

    /** Publié (visible des apprenants) ? */
    public boolean isPublished() {
        return published == null || published;
    }

    public boolean isCreatedOnline() {
        return createdOnline;
    }

    public boolean isEditedOnline() {
        return editedOnline;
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
        if (getDuration().equals(value)) {
            return this;
        }
        Course copy = copy();
        copy.duration = value == null ? CourseDuration.NONE : value;
        return copy;
    }
}
