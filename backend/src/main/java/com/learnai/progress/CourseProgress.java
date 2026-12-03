package com.learnai.progress;

import com.learnai.roadmap.ProgressStatus;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Progression d'un apprenant sur un cours (au plus un document par couple utilisateur/cours), acquise en suivant
 * le cours (STARTED à l'ouverture, VALIDATED par examen). La validation par positionnement n'y est jamais écrite :
 * elle est déduite de {@code placement_results}. L'ancien format ({@code source=PLACEMENT},
 * {@code statusBeforePlacement}) n'est plus lu ni converti : {@link LegacyProgressFormatGuard} refuse de démarrer s'il en reste.
 * <p>
 * Lecture en cours (story #25, écrite par {@code PUT /api/progress/{courseId}}, absente avant la première
 * ouverture d'une section) : {@code lastSection} (dernière section ouverte), {@code lastSectionAt},
 * {@code sectionsRead} (nombre de sections lues, ne fait que croître) et {@code totalSections} (sections du cours à
 * cette date). Copie d'affichage pour la roadmap (une seule requête) : la liste des sections lues qui conditionne
 * l'examen reste {@code course_section_reads}. {@code updatedAt} ne change pas avec la lecture (il date le
 * statut et sert à l'annulation conditionnelle d'une validation).
 */
@Document(collection = "course_progress")
@CompoundIndex(name = "uk_progress_user_course", def = "{'userId': 1, 'courseId': 1}", unique = true)
public class CourseProgress {

    @Id
    private String id;

    private String userId;

    private String courseId;

    private ProgressStatus status;

    private Instant updatedAt;

    private Integer lastSection;

    private Instant lastSectionAt;

    private Integer sectionsRead;

    private Integer totalSections;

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

    public Integer getLastSection() {
        return lastSection;
    }

    public Instant getLastSectionAt() {
        return lastSectionAt;
    }

    public Integer getSectionsRead() {
        return sectionsRead;
    }

    public Integer getTotalSections() {
        return totalSections;
    }
}
