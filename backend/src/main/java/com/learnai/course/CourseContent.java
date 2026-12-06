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

    /** Story #30 : contenu modifié en ligne : le chargement des fichiers ne le remplace ni ne le supprime plus. */
    private boolean editedOnline;

    protected CourseContent() {
    }

    /** Contenu d'un cours à partir de son Markdown source (découpé et validé par {@link CourseMarkdown#split}). */
    public static CourseContent of(String id, String markdown, boolean editedOnline) {
        CourseContent content = new CourseContent(id, CourseMarkdown.split(id, markdown));
        content.markdown = markdown;
        content.editedOnline = editedOnline;
        return content;
    }

    /** Markdown source ; reconstitué à partir des sections pour un document ancien. */
    public String source() {
        if (markdown != null) {
            return markdown;
        }
        StringBuilder md = new StringBuilder();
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
