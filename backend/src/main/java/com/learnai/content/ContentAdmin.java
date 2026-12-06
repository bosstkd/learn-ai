package com.learnai.content;

import com.learnai.course.CourseSection;
import java.util.List;

/** Story #30 : corps et réponses de l'administration du contenu ({@code /api/admin/courses}, {@code /api/admin/steps}). */
public final class ContentAdmin {

    private ContentAdmin() {
    }

    /**
     * Création ({@code id} obligatoire, slug) ou modification d'un cours ; {@code roadmapId} absent = roadmap de
     * l'étape ; {@code markdown} absent à la modification = contenu inchangé.
     */
    public record CourseRequest(String id, String stepId, String title, String summary, String markdown) {
    }

    /** Création ou modification d'une étape ; {@code prerequisites} absent = étape précédente, {@code []} = aucun. */
    public record StepRequest(String id, String roadmapId, String title, String description,
                              List<String> prerequisites) {
    }

    public record PreviewRequest(String markdown) {
    }

    /** Aperçu du Markdown : sections telles que les verront les apprenants, durées de lecture et de pratique. */
    public record Preview(List<CourseSection> sections, int readingMinutes, int practiceMinutes) {
    }

    public record RoadmapRef(String id, String title) {
    }

    /** Structure COMPLÈTE d'une roadmap (cours non publiés et étapes masquées compris). */
    public record Structure(String roadmapId, String roadmapTitle, List<RoadmapRef> roadmaps, List<StepItem> steps) {
    }

    /** Étape ; {@code hiddenFromLearners} = aucun cours publié (étape en préparation). */
    public record StepItem(String id, int order, String title, String description, List<String> prerequisites,
                           boolean createdOnline, boolean editedOnline, boolean hiddenFromLearners,
                           List<CourseItem> courses) {
    }

    /** Cours dans la structure ; {@code hasExam} = examen servi (condition de publication). */
    public record CourseItem(String id, int order, String title, String summary, boolean published,
                             boolean createdOnline, boolean editedOnline, boolean hasExam) {
    }

    /** Cours à éditer : méta, Markdown source et état de publication. */
    public record CourseDetail(String id, String roadmapId, String stepId, int order, String title, String summary,
                               boolean published, boolean createdOnline, boolean editedOnline, String markdown,
                               boolean hasContent, boolean hasExam, List<String> publicationBlockers) {
    }
}
