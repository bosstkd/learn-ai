package com.learnai.course;

import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Contenu pédagogique d'un cours (identifiant = slug du cours), séparé du document {@code courses}
 * pour que le calcul de la roadmap ne charge pas le Markdown.
 */
@Document(collection = "course_contents")
public class CourseContent {

    @Id
    private String id;

    private List<CourseSection> sections;

    protected CourseContent() {
    }

    public CourseContent(String id, List<CourseSection> sections) {
        this.id = id;
        this.sections = List.copyOf(sections);
    }

    public String getId() {
        return id;
    }

    public List<CourseSection> getSections() {
        return sections == null ? List.of() : sections;
    }
}
