package com.learnai.course;

import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Contenu pédagogique d'un cours (identifiant = slug du cours), séparé du document {@code courses}
 * pour que le calcul de la roadmap ne charge pas le Markdown. {@code durationMinutes} (temps de lecture,
 * {@link CourseMarkdown#totalMinutes}) et {@code practiceMinutes} ({@link CourseMarkdown#practiceMinutes}) sont
 * stockés pour être lus par projection sans les sections.
 */
@Document(collection = "course_contents")
public class CourseContent {

    @Id
    private String id;

    private List<CourseSection> sections;

    /** Absent ({@code null}) dans un document écrit avant son introduction : recalculé à la lecture. */
    private Integer durationMinutes;

    /** Absent ({@code null}) dans un document écrit avant son introduction : recalculé à la lecture. */
    private Integer practiceMinutes;

    /**
     * Story #30 : Markdown SOURCE du cours (tel que rédigé, points clés compris), relu par l'éditeur de
     * l'administration ; {@code null} dans un document écrit avant la story (reconstitué par {@link #source()}).
     */
    private String markdown;

    /**
     * Story #41 : résumé de la leçon ({@link CourseMarkdown#lessonSummary}, 3 à 5 points) ; {@code null} dans un
     * document écrit avant la story (liste vide à la lecture).
     */
    private List<String> lessonSummary;

    /** Story #30 : contenu modifié en ligne : le chargement des fichiers ne le remplace ni ne le supprime plus. */
    private boolean editedOnline;

    /** Story #114 : empreinte ({@code FileVersions.markdown}) du fichier écrit, ou base de la modification en ligne. */
    private String fileSha256;

    /** Story #114 : version plus récente du fichier, ignorée parce que le contenu est modifié en ligne. */
    private String pendingFileSha256;

    protected CourseContent() {
    }

    /**
     * Contenu d'un cours à partir de son Markdown source (découpé et validé par {@link CourseMarkdown#split} ; résumé
     * de leçon OBLIGATOIRE, {@link CourseMarkdown#lessonSummary}, story #41).
     */
    public static CourseContent of(String id, String markdown, boolean editedOnline) {
        CourseContent content = new CourseContent(id, CourseMarkdown.split(id, markdown));
        content.lessonSummary = CourseMarkdown.lessonSummary(id, markdown);
        content.markdown = markdown;
        content.editedOnline = editedOnline;
        return content;
    }

    /** Contenu écrit par le seeder d'après son fichier Markdown (empreinte du fichier retenue). */
    public static CourseContent fromFile(String id, String markdown) {
        CourseContent content = of(id, markdown, false);
        content.fileSha256 = com.learnai.roadmap.FileVersions.markdown(markdown);
        return content;
    }

    /** Ce contenu (nouvellement construit) reprend le suivi de fichier de {@code previous} (story #114). */
    public CourseContent keepingFileVersions(CourseContent previous) {
        if (previous != null) {
            this.fileSha256 = previous.fileSha256;
            this.pendingFileSha256 = previous.pendingFileSha256;
        }
        return this;
    }

    /** Story #115 : ce contenu avec ce suivi de fichier ({@code FileVersions.track}) ; modifie l'objet. */
    public CourseContent withFileTracking(com.learnai.roadmap.FileVersions.Tracking tracking) {
        this.fileSha256 = tracking.fileSha256();
        this.pendingFileSha256 = tracking.pendingFileSha256();
        return this;
    }

    /** Ce contenu, avec une version de fichier en attente ({@code null} = aucune) ; modifie l'objet. */
    public CourseContent withPendingFileVersion(String pending) {
        this.pendingFileSha256 = pending;
        return this;
    }

    public String getFileSha256() {
        return fileSha256;
    }

    public String getPendingFileSha256() {
        return pendingFileSha256;
    }

    /** Markdown source ; reconstitué à partir des sections pour un document ancien. */
    public String source() {
        if (markdown != null) {
            return markdown;
        }
        StringBuilder md = new StringBuilder();
        if (!getLessonSummary().isEmpty()) {
            md.append("### ").append(CourseMarkdown.LESSON_SUMMARY_HEADING).append("\n\n");
            getLessonSummary().forEach(p -> md.append("- ").append(p).append('\n'));
            md.append('\n');
        }
        for (CourseSection section : getSections()) {
            md.append("## ").append(section.title()).append("\n\n").append(section.markdown().strip()).append("\n\n");
            if (!section.keyTakeaways().isEmpty()) {
                md.append("### ").append(CourseMarkdown.KEY_TAKEAWAYS_HEADING).append("\n\n");
                section.keyTakeaways().forEach(k -> md.append("- ").append(k).append('\n'));
                md.append('\n');
            }
        }
        return md.toString();
    }

    /** Résumé de la leçon (story #41) ; vide pour un document antérieur. */
    public List<String> getLessonSummary() {
        return lessonSummary == null ? List.of() : lessonSummary;
    }

    public boolean isEditedOnline() {
        return editedOnline;
    }

    public CourseContent(String id, List<CourseSection> sections) {
        this.id = id;
        this.sections = List.copyOf(sections);
        this.durationMinutes = CourseMarkdown.totalMinutes(this.sections);
        this.practiceMinutes = CourseMarkdown.practiceMinutes(this.sections);
    }

    public String getId() {
        return id;
    }

    public List<CourseSection> getSections() {
        return sections == null ? List.of() : sections;
    }

    /** Temps de lecture (minutes). */
    public int getDurationMinutes() {
        return durationMinutes != null ? durationMinutes : CourseMarkdown.totalMinutes(getSections());
    }

    /** Temps de pratique des exemples de code (minutes). */
    public int getPracticeMinutes() {
        return practiceMinutes != null ? practiceMinutes : CourseMarkdown.practiceMinutes(getSections());
    }
}
