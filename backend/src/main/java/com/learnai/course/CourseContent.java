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

    protected CourseContent() {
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
