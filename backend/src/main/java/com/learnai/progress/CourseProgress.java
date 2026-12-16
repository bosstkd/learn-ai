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
 * {@code statusBeforePlacement}) n'est plus lu : {@link LegacyProgressFormatRepair} le convertit au démarrage s'il en reste.
 * <p>
 * Lecture en cours (story #25, écrite par {@code PUT /api/progress/{courseId}}, absente avant la première
 * ouverture d'une section) : {@code lastSection} (dernière section ouverte) et {@code lastSectionAt}. Les sections
 * lues ne sont PAS recopiées ici (story #94) : la seule liste est {@code course_section_reads} ; les anciens champs
 * {@code sectionsRead}/{@code totalSections} sont retirés par la migration {@code 011-progress-section-copies}.
 * {@code updatedAt} ne change pas avec la lecture (il date le statut et sert à l'annulation conditionnelle d'une
 * validation).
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

    /** Story #110 : défilement dans la dernière section (pourcentage 0..100), null = haut de la section. */
    private Integer lastSectionScroll;

    /** Story #112 : ancre de lecture dans la dernière section (bloc, empreinte, décalage), null = aucune. */
    private Integer lastSectionBlock;

    private String lastSectionBlockKey;

    private Integer lastSectionBlockOffset;

    /**
     * Story #251 : réussite de l'exercice de code (tous ses tests cachés passés), écrite UNE fois par le serveur
     * ({@link ProgressService#recordExercisePassed}) ; null tant qu'il n'est pas réussi.
     */
    private Instant exercisePassedAt;

    /** Story #251 : identifiant de l'exercice réussi (fichier d'exercice). */
    private String exercisePassedId;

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

    public Instant getExercisePassedAt() {
        return exercisePassedAt;
    }

    public String getExercisePassedId() {
        return exercisePassedId;
    }

    public Integer getLastSection() {
        return lastSection;
    }

    public Instant getLastSectionAt() {
        return lastSectionAt;
    }

    public Integer getLastSectionScroll() {
        return lastSectionScroll;
    }

    public Integer getLastSectionBlock() {
        return lastSectionBlock;
    }

    public String getLastSectionBlockKey() {
        return lastSectionBlockKey;
    }

    public Integer getLastSectionBlockOffset() {
        return lastSectionBlockOffset;
    }

    /** Ancre de lecture enregistrée (story #112), null si aucune. */
    public com.learnai.course.ReadingAnchor lastSectionAnchor() {
        return com.learnai.course.ReadingAnchor.of(lastSectionBlock, lastSectionBlockKey, lastSectionBlockOffset);
    }
}
