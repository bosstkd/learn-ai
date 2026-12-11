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
    public record CourseRequest(String id, String stepId, String title, String summary, String markdown,
                                String titleFr, String summaryFr, String markdownFr) {

        /**
         * Sans variante française (story #131 : {@code titleFr}/{@code summaryFr}/{@code markdownFr} absents =
         * variante française INCHANGÉE ; chaîne vide = variante retirée).
         */
        public CourseRequest(String id, String stepId, String title, String summary, String markdown) {
            this(id, stepId, title, summary, markdown, null, null, null);
        }
    }

    /**
     * Création ou modification d'une étape ; {@code prerequisites} absent = étape précédente, {@code []} = aucun ;
     * story #131 : {@code titleFr}/{@code descriptionFr} comme pour les cours (absent = inchangé, vide = retiré).
     */
    public record StepRequest(String id, String roadmapId, String title, String description,
                              List<String> prerequisites, String titleFr, String descriptionFr) {

        public StepRequest(String id, String roadmapId, String title, String description, List<String> prerequisites) {
            this(id, roadmapId, title, description, prerequisites, null, null);
        }
    }

    /** {@code courseId} facultatif (story #115) : exceptions de langue du cours édité. */
    public record PreviewRequest(String markdown, String courseId) {
        public PreviewRequest(String markdown) {
            this(markdown, null);
        }
    }

    /**
     * Aperçu du Markdown : sections telles que les verront les apprenants, durées de lecture et de pratique ;
     * story #115 : {@code languageIssues} = problèmes relevés par le contrôle d'anglais (EnglishText) ; story #41 :
     * {@code lessonSummary} = résumé de la leçon (3 à 5 points).
     */
    public record Preview(List<CourseSection> sections, int readingMinutes, int practiceMinutes,
                          List<String> languageIssues, List<String> lessonSummary) {

        public Preview {
            lessonSummary = lessonSummary == null ? List.of() : List.copyOf(lessonSummary);
        }

        public Preview(List<CourseSection> sections, int readingMinutes, int practiceMinutes,
                       List<String> languageIssues) {
            this(sections, readingMinutes, practiceMinutes, languageIssues, null);
        }
    }

    public record RoadmapRef(String id, String title) {
    }

    /** Structure COMPLÈTE d'une roadmap (cours non publiés et étapes masquées compris). */
    public record Structure(String roadmapId, String roadmapTitle, List<RoadmapRef> roadmaps, List<StepItem> steps) {
    }

    /**
     * Étape ; {@code hiddenFromLearners} = aucun cours publié (étape en préparation) ; story #114 :
     * {@code fileUpdatePending} = le fichier livré a une version plus récente, ignorée parce que l'étape est gérée en
     * ligne ; {@code revertible} = étape des fichiers gérée en ligne (peut être rendue à son fichier).
     * Story #153 : {@code hiddenFromLearners} = aussi vrai pour un module retiré ({@code published} faux).
     */
    public record StepItem(String id, int order, String title, String description, List<String> prerequisites,
                           boolean createdOnline, boolean editedOnline, boolean hiddenFromLearners,
                           List<CourseItem> courses, boolean fileUpdatePending, boolean revertible,
                           String titleFr, String descriptionFr, boolean published, String publication) {

        /**
         * Story #153 : {@code published} = publication PROPRE au module (faux = retiré par un admin) ;
         * {@code publication} = état vu par les apprenants ({@code RoadmapCatalog.ModulePublication} :
         * PUBLISHED, NO_PUBLISHED_COURSE, UNPUBLISHED). Constructeur 13 args = publié et visible (sauf caché).
         */
        public StepItem(String id, int order, String title, String description, List<String> prerequisites,
                        boolean createdOnline, boolean editedOnline, boolean hiddenFromLearners,
                        List<CourseItem> courses, boolean fileUpdatePending, boolean revertible,
                        String titleFr, String descriptionFr) {
            this(id, order, title, description, prerequisites, createdOnline, editedOnline, hiddenFromLearners,
                    courses, fileUpdatePending, revertible, titleFr, descriptionFr, true,
                    hiddenFromLearners ? "NO_PUBLISHED_COURSE" : "PUBLISHED");
        }

        /** Sans variantes françaises (story #131 : {@code titleFr}/{@code descriptionFr}, {@code null} = absente). */
        public StepItem(String id, int order, String title, String description, List<String> prerequisites,
                        boolean createdOnline, boolean editedOnline, boolean hiddenFromLearners,
                        List<CourseItem> courses, boolean fileUpdatePending, boolean revertible) {
            this(id, order, title, description, prerequisites, createdOnline, editedOnline, hiddenFromLearners,
                    courses, fileUpdatePending, revertible, null, null);
        }
    }

    /**
     * Cours dans la structure ; {@code hasExam} = examen servi (condition de publication) ; story #114 :
     * {@code fileUpdatePending}/{@code revertible} comme pour les étapes (cours ou contenu).
     */
    public record CourseItem(String id, int order, String title, String summary, boolean published,
                             boolean createdOnline, boolean editedOnline, boolean hasExam, boolean fileUpdatePending,
                             boolean revertible, int missingTranslations) {

        /** Story #131 : {@code missingTranslations} = nombre de textes français absents du cours (0 = traduit). */
        public CourseItem(String id, int order, String title, String summary, boolean published,
                          boolean createdOnline, boolean editedOnline, boolean hasExam, boolean fileUpdatePending,
                          boolean revertible) {
            this(id, order, title, summary, published, createdOnline, editedOnline, hasExam, fileUpdatePending,
                    revertible, 0);
        }
    }

    /**
     * Cours à éditer : méta, Markdown source et état de publication. Story #114 : {@code fileUpdatePending},
     * {@code revertible} ; {@code contentSha256} = empreinte de la version affichée (relecture) ; {@code review} =
     * relecture de la version actuelle ; {@code reviewRequired} = {@code CONTENT_REQUIRE_HUMAN_REVIEW}. Story #115 :
     * {@code languageIssues} = problèmes du contrôle d'anglais (titre, résumé, contenu, examen, cartes saisies en
     * ligne) ; non vide => publication bloquée ({@code NOT_ENGLISH}). Story #127 : {@code blockers} = mêmes motifs
     * que {@code publicationBlockers} (anglais, conservé), avec leur code et leurs paramètres.
     */
    public record CourseDetail(String id, String roadmapId, String stepId, int order, String title, String summary,
                               boolean published, boolean createdOnline, boolean editedOnline, String markdown,
                               boolean hasContent, boolean hasExam, List<String> publicationBlockers,
                               boolean fileUpdatePending, boolean revertible, String contentSha256,
                               ReviewView review, boolean reviewRequired, List<String> languageIssues,
                               List<Blocker> blockers, List<String> missingTranslations, String titleFr,
                               String summaryFr, String markdownFr) {

        /** Sans variantes françaises saisies (story #131 : {@code titleFr}/{@code summaryFr}/{@code markdownFr}). */
        public CourseDetail(String id, String roadmapId, String stepId, int order, String title, String summary,
                            boolean published, boolean createdOnline, boolean editedOnline, String markdown,
                            boolean hasContent, boolean hasExam, List<String> publicationBlockers,
                            boolean fileUpdatePending, boolean revertible, String contentSha256,
                            ReviewView review, boolean reviewRequired, List<String> languageIssues,
                            List<Blocker> blockers, List<String> missingTranslations) {
            this(id, roadmapId, stepId, order, title, summary, published, createdOnline, editedOnline, markdown,
                    hasContent, hasExam, publicationBlockers, fileUpdatePending, revertible, contentSha256, review,
                    reviewRequired, languageIssues, blockers, missingTranslations, null, null, null);
        }

        /** Sans rapport de traduction (story #128 : {@code missingTranslations} = textes français absents). */
        public CourseDetail(String id, String roadmapId, String stepId, int order, String title, String summary,
                            boolean published, boolean createdOnline, boolean editedOnline, String markdown,
                            boolean hasContent, boolean hasExam, List<String> publicationBlockers,
                            boolean fileUpdatePending, boolean revertible, String contentSha256,
                            ReviewView review, boolean reviewRequired, List<String> languageIssues,
                            List<Blocker> blockers) {
            this(id, roadmapId, stepId, order, title, summary, published, createdOnline, editedOnline, markdown,
                    hasContent, hasExam, publicationBlockers, fileUpdatePending, revertible, contentSha256, review,
                    reviewRequired, languageIssues, blockers, List.of());
        }
    }

    /**
     * Story #127 : motif de blocage de la publication PAR CODE ({@code code} = {@link com.learnai.error.ErrorCode},
     * {@code params} = ses paramètres, {@code message} = texte anglais formaté, identique à
     * {@code publicationBlockers}) : le front l'affiche dans la langue de l'interface ({@code errors.<code>}).
     */
    public record Blocker(String code, String message, java.util.Map<String, Object> params) {
        public static Blocker of(com.learnai.error.ErrorCode code, java.util.Map<String, Object> params) {
            return new Blocker(code.name(), code.format(params), java.util.Map.copyOf(params));
        }
    }

    /**
     * Relecture de la version actuelle : {@code source} = {@code FILES} (contenu livré : registre
     * {@code course-reviews.json}, script) ou {@code ONLINE} (contenu géré en ligne : relecture enregistrée ici) ;
     * {@code kind} = HUMAN | AI_ASSISTED | NOT_REVIEWED ; {@code reviewer}/{@code reviewedAt} pour une relecture en
     * ligne à jour.
     */
    public record ReviewView(String source, String kind, String reviewer, java.time.Instant reviewedAt) {
    }

    /** Relecture en ligne : version relue ({@code contentSha256} affichée) et points cochés (les six exigés). */
    public record ReviewRequest(String contentSha256, List<String> checked) {
    }

    /**
     * Export d'un cours pour le contrôle rédactionnel (LanguageTool) : {@code scripts/online-content-check.py}
     * l'écrit au format des fichiers livrés ({@code courses/<id>.md}, {@code exams/<id>.json}) et lance
     * {@code content-check}.
     */
    public record Export(String courseId, String markdown, java.util.Map<String, Object> exam) {
    }
}
