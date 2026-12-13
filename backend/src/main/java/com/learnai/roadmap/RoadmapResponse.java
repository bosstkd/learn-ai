package com.learnai.roadmap;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.List;

/**
 * Roadmap telle que vue par un apprenant : étapes ordonnées, statuts et progression.
 * {@code placement} : niveau de départ attribué par le questionnaire de positionnement ({@code null} s'il n'a
 * pas encore été passé). {@code placementSkippedAt} : date à laquelle l'apprenant a choisi d'ignorer le
 * questionnaire ({@code null} s'il ne l'a jamais ignoré) ; l'interface n'affiche plus l'invitation.
 * {@code placementAvailable} : cette roadmap a un questionnaire de positionnement ({@code GET
 * /api/placement/questionnaire?roadmapId=}) ; sinon l'interface n'invite pas à le passer.
 * {@code reviews} : révisions espacées dues (examens de cours validés à repasser), de la plus ancienne à la plus
 * récente ; vide si aucune.
 * {@code flashcardsDue} : nombre de flashcards des cours validés de cette roadmap à réviser aujourd'hui (SM-2).
 * {@code resume} : cours à reprendre (bouton « Continue » du tableau de bord, story #25) = cours non validé et
 * accessible de cette roadmap dont une section a été ouverte le plus récemment ; {@code null} si aucun.
 */
public record RoadmapResponse(String id, String title, String description, Progress progress, List<StepView> steps,
                              PlacementSummary placement, Instant placementSkippedAt, boolean placementAvailable,
                              List<DueReview> reviews, int flashcardsDue, Resume resume) {

    /**
     * Story #163 : cours validés (avec examen) exigés pour ouvrir le quiz de révision mixte. Valeur UNIQUE (reprise par
     * {@code quiz/ReviewQuizPlan.MIN_VALIDATED_COURSES}) envoyée à l'écran par {@link #reviewQuizMinCourses()} :
     * l'interface n'en garde aucune copie.
     */
    public static final int REVIEW_QUIZ_MIN_COURSES = 2;

    /** Story #163 : seuil d'ouverture du quiz mixte, sérialisé dans chaque réponse de roadmap. */
    @JsonProperty("reviewQuizMinCourses")
    public int reviewQuizMinCourses() {
        return REVIEW_QUIZ_MIN_COURSES;
    }

    public RoadmapResponse(String id, String title, String description, Progress progress, List<StepView> steps,
                           PlacementSummary placement, Instant placementSkippedAt, boolean placementAvailable,
                           List<DueReview> reviews, int flashcardsDue) {
        this(id, title, description, progress, steps, placement, placementSkippedAt, placementAvailable, reviews,
                flashcardsDue, null);
    }

    public RoadmapResponse(String id, String title, String description, Progress progress, List<StepView> steps,
                           PlacementSummary placement, Instant placementSkippedAt, boolean placementAvailable,
                           List<DueReview> reviews) {
        this(id, title, description, progress, steps, placement, placementSkippedAt, placementAvailable, reviews, 0);
    }

    public RoadmapResponse(String id, String title, String description, Progress progress, List<StepView> steps,
                           PlacementSummary placement, Instant placementSkippedAt, boolean placementAvailable) {
        this(id, title, description, progress, steps, placement, placementSkippedAt, placementAvailable, List.of());
    }

    public RoadmapResponse(String id, String title, String description, Progress progress, List<StepView> steps,
                           PlacementSummary placement, Instant placementSkippedAt) {
        this(id, title, description, progress, steps, placement, placementSkippedAt, false);
    }

    public RoadmapResponse(String id, String title, String description, Progress progress, List<StepView> steps,
                           PlacementSummary placement) {
        this(id, title, description, progress, steps, placement, null, false);
    }

    public RoadmapResponse withPlacement(PlacementSummary summary, Instant skippedAt, boolean available) {
        return new RoadmapResponse(id, title, description, progress, steps, summary, skippedAt, available, reviews,
                flashcardsDue, resume);
    }

    public RoadmapResponse withReviews(List<DueReview> dueReviews) {
        return new RoadmapResponse(id, title, description, progress, steps, placement, placementSkippedAt,
                placementAvailable, List.copyOf(dueReviews), flashcardsDue, resume);
    }

    public RoadmapResponse withFlashcardsDue(int count) {
        return new RoadmapResponse(id, title, description, progress, steps, placement, placementSkippedAt,
                placementAvailable, reviews, count, resume);
    }

    /** Même roadmap avec les étapes {@code stepViews} (cours complétés par la lecture) et le point de reprise {@code value}. */
    public RoadmapResponse withActivity(List<StepView> stepViews, Resume value) {
        return new RoadmapResponse(id, title, description, progress, List.copyOf(stepViews), placement,
                placementSkippedAt, placementAvailable, reviews, flashcardsDue, value);
    }

    /**
     * Point de reprise : dernière section ouverte ({@code section}, à partir de 1) d'un cours, avec le nombre de
     * sections lues et le nombre de sections du cours.
     */
    public record Resume(String courseId, String courseTitle, String stepId, int section, int sectionsRead,
                         int totalSections) {
    }

    /** Révision espacée due : repasser l'examen du cours (validé) pour ancrer durablement ses notions. */
    public record DueReview(String courseId, String courseTitle, Instant dueAt, int lastScorePercent) {
    }

    public record PlacementSummary(String levelId, String levelTitle, Instant completedAt) {
    }

    /** {@code percent} = cours validés / cours au total, arrondi à l'entier inférieur (100 seulement si tout est validé). */
    public record Progress(int validatedCourses, int totalCourses, int percent) {

        public static Progress of(int validated, int total) {
            return new Progress(validated, total, total == 0 ? 0 : (int) (validated * 100L / total));
        }
    }

    /**
     * {@code missingPrerequisites} : cours à valider pour débloquer l'étape (vide si elle n'est pas verrouillée).
     * {@code prerequisites} : modules (étapes) requis directement par celui-ci, validés ou non.
     */
    public record StepView(String id, int order, String title, String description, Status status,
                           Progress progress, List<CourseView> courses, List<Prerequisite> missingPrerequisites,
                           List<RequiredStep> prerequisites) {

        public StepView(String id, int order, String title, String description, Status status, Progress progress,
                        List<CourseView> courses, List<Prerequisite> missingPrerequisites) {
            this(id, order, title, description, status, progress, courses, missingPrerequisites, List.of());
        }

        public StepView withCourses(List<CourseView> views) {
            return new StepView(id, order, title, description, status, progress, List.copyOf(views),
                    missingPrerequisites, prerequisites);
        }
    }

    /** Module prérequis d'une étape ; {@code validated} : tous ses cours sont validés. */
    public record RequiredStep(String stepId, String title, boolean validated) {
    }

    /**
     * Cours non encore validé qui conditionne le déblocage d'une étape, ou module prérequis qui n'a encore aucun
     * cours ({@code courseId} et {@code courseTitle} {@code null}, {@link #emptyStep}) : un tel module ne peut pas
     * être validé, il bloque donc ses suivants jusqu'à ce qu'un cours y soit ajouté.
     */
    public record Prerequisite(String stepId, String stepTitle, String courseId, String courseTitle) {

        /** Entrée « module sans cours ». */
        public static Prerequisite emptyStep(String stepId, String stepTitle) {
            return new Prerequisite(stepId, stepTitle, null, null);
        }

        static String emptyStepKey(String stepId) {
            return "step:" + stepId;
        }

        /** Vrai si l'entrée désigne un module sans cours. */
        @com.fasterxml.jackson.annotation.JsonProperty("emptyStep")
        public boolean isEmptyStep() {
            return courseId == null;
        }

        /** Clé de dédoublonnage : le cours, ou le module s'il est vide. */
        String key() {
            return courseId != null ? courseId : emptyStepKey(stepId);
        }
    }

    /**
     * {@code validatedByPlacement} : cours VALIDATED par le questionnaire de positionnement (et non par examen).
     * {@code durationMinutes} : durée estimée totale = somme des parts de {@code duration} (lecture, pratique,
     * examen).
     * {@code lastSection} : dernière section ouverte par l'apprenant ({@code null} si jamais ouvert),
     * {@code sectionsRead} / {@code totalSections} : sections lues / sections du cours (0 / 0 si inconnu).
     */
    public record CourseView(String id, int order, String title, String summary, int durationMinutes,
                             Status status, boolean validatedByPlacement, CourseDuration duration,
                             Integer lastSection, int sectionsRead, int totalSections) {

        public CourseView {
            duration = duration == null ? CourseDuration.content(durationMinutes, 0) : duration;
        }

        public CourseView(String id, int order, String title, String summary, int durationMinutes, Status status,
                          boolean validatedByPlacement, CourseDuration duration) {
            this(id, order, title, summary, durationMinutes, status, validatedByPlacement, duration, null, 0, 0);
        }

        /** Même cours avec la lecture en cours de l'apprenant ({@code null} = inchangé). */
        public CourseView withActivity(CourseActivity activity) {
            return activity == null ? this : new CourseView(id, order, title, summary, durationMinutes, status,
                    validatedByPlacement, duration, activity.lastSection(), activity.sectionsRead(),
                    activity.totalSections());
        }

        /** Durée de lecture seule (tests). */
        public CourseView(String id, int order, String title, String summary, int durationMinutes, Status status,
                          boolean validatedByPlacement) {
            this(id, order, title, summary, durationMinutes, status, validatedByPlacement, null);
        }
    }
}
