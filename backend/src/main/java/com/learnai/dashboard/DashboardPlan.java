package com.learnai.dashboard;

import com.learnai.roadmap.RoadmapResponse;
import com.learnai.roadmap.RoadmapResponse.CourseView;
import com.learnai.roadmap.RoadmapResponse.StepView;
import com.learnai.roadmap.Status;

/**
 * Calculs PURS du tableau de bord (story #44) à partir de la roadmap de l'apprenant (statuts + point de reprise) et
 * des révisions dues.
 */
public final class DashboardPlan {

    private DashboardPlan() {
    }

    /**
     * Modules validés : un module (étape) compte s'il a au moins un cours (une étape vide n'est jamais validée) ; il
     * est validé quand tous ses cours le sont. {@code percent} arrondi à l'entier inférieur.
     */
    public static ModuleProgress modules(RoadmapResponse roadmap) {
        int total = 0;
        int validated = 0;
        for (StepView step : roadmap.steps()) {
            if (step.courses().isEmpty()) {
                continue;
            }
            total++;
            if (step.status() == Status.VALIDATED) {
                validated++;
            }
        }
        return ModuleProgress.of(validated, total);
    }

    /**
     * Prochaine leçon : le point de reprise de la roadmap (dernière section ouverte d'un cours ni validé ni
     * verrouillé), sinon le premier cours commencé ou disponible dans l'ordre du parcours ; tout validé =>
     * {@code ROADMAP_COMPLETED} ; rien d'ouvrable => {@code OPEN_ROADMAP}.
     */
    public static DashboardAction nextLesson(RoadmapResponse roadmap) {
        RoadmapResponse.Resume resume = roadmap.resume();
        if (resume != null) {
            return new DashboardAction(DashboardAction.Kind.CONTINUE_COURSE, resume.courseId(), resume.courseTitle(),
                    resume.stepId(), resume.section(), 0);
        }
        int courses = 0;
        int validated = 0;
        for (StepView step : roadmap.steps()) {
            for (CourseView course : step.courses()) {
                courses++;
                if (course.status() == Status.VALIDATED) {
                    validated++;
                } else if (course.status() == Status.IN_PROGRESS || course.status() == Status.AVAILABLE) {
                    boolean resumable = course.status() == Status.IN_PROGRESS && course.lastSection() != null;
                    return new DashboardAction(
                            resumable ? DashboardAction.Kind.CONTINUE_COURSE : DashboardAction.Kind.START_COURSE,
                            course.id(), course.title(), step.id(), resumable ? course.lastSection() : null, 0);
                }
            }
        }
        return DashboardAction.of(courses > 0 && validated == courses
                ? DashboardAction.Kind.ROADMAP_COMPLETED : DashboardAction.Kind.OPEN_ROADMAP);
    }

    /**
     * Action principale : les révisions du jour passent avant la leçon suivante (une révision espacée perd de son
     * effet si elle est repoussée) : flashcards dues d'abord, puis examen à réviser ({@code firstExamReview} = le
     * plus anciennement dû, {@code null} si aucun), sinon {@code nextLesson}.
     */
    public static DashboardAction primary(int flashcardsDue, int examReviewsDue,
                                          RoadmapResponse.DueReview firstExamReview, DashboardAction nextLesson) {
        if (flashcardsDue > 0) {
            return new DashboardAction(DashboardAction.Kind.REVIEW_FLASHCARDS, null, null, null, null,
                    flashcardsDue);
        }
        if (examReviewsDue > 0 && firstExamReview != null) {
            return new DashboardAction(DashboardAction.Kind.REVIEW_EXAM, firstExamReview.courseId(),
                    firstExamReview.courseTitle(), null, null, examReviewsDue);
        }
        return nextLesson;
    }

    /** Modules validés sur le total de la roadmap. */
    public record ModuleProgress(int validatedModules, int totalModules, int percent) {

        public static ModuleProgress of(int validated, int total) {
            return new ModuleProgress(validated, total, total == 0 ? 0 : (int) (validated * 100L / total));
        }
    }
}
