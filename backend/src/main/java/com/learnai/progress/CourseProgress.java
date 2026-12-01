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

    /**
     * {@code null} équivaut à {@link ProgressSource#LEARNING}. {@link ProgressSource#PLACEMENT} n'est plus écrit
     * (ancien format, converti au démarrage).
     */
    private ProgressSource source;

    /** Ancien format uniquement : statut avant la validation par positionnement. */
    private ProgressStatus statusBeforePlacement;

    protected CourseProgress() {
    }

    public CourseProgress(String userId, String courseId, ProgressStatus status, Instant updatedAt) {
        this(userId, courseId, status, updatedAt, ProgressSource.LEARNING);
    }

    public CourseProgress(String userId, String courseId, ProgressStatus status, Instant updatedAt,
                          ProgressSource source) {
        this.userId = userId;
        this.courseId = courseId;
        this.status = status;
        this.updatedAt = updatedAt;
        this.source = source;
    }

    /** Examen réussi : le cours est validé par l'apprentissage, définitivement (le positionnement n'y touche plus). */
    public void validateByExam(Instant at) {
        this.status = ProgressStatus.VALIDATED;
        this.source = ProgressSource.LEARNING;
        this.statusBeforePlacement = null;
        this.updatedAt = at;
    }

    /**
     * Ancien format : annule la validation par positionnement en rétablissant le statut antérieur.
     *
     * @return {@code false} si le cours n'avait aucune progression avant (le document est alors à supprimer)
     */
    public boolean revertPlacement(Instant at) {
        if (statusBeforePlacement == null) {
            return false;
        }
        this.status = statusBeforePlacement;
        this.statusBeforePlacement = null;
        this.source = ProgressSource.LEARNING;
        this.updatedAt = at;
        return true;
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

    public ProgressSource getSource() {
        return source == null ? ProgressSource.LEARNING : source;
    }

    /**
     * Ancien format (avant la story #67) : cours validé par positionnement directement dans {@code course_progress}.
     * Ces documents sont convertis au démarrage par {@code LegacyPlacementProgressMigration}.
     */
    public boolean isValidatedByPlacement() {
        return status == ProgressStatus.VALIDATED && getSource() == ProgressSource.PLACEMENT;
    }

    /**
     * Statut acquis par l'apprentissage seul ({@code null} = aucune progression). Pour un document de l'ancien
     * format validé par positionnement, c'est le statut antérieur au positionnement : la validation par
     * positionnement est désormais déduite du résultat de positionnement ({@code placement_results}).
     */
    public ProgressStatus learningStatus() {
        return isValidatedByPlacement() ? statusBeforePlacement : status;
    }
}
