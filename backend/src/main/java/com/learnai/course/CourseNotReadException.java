package com.learnai.course;

import java.util.List;

/**
 * 403 : l'examen n'est accessible qu'une fois toutes les sections du cours lues (story #22) ;
 * {@link #getUnreadSections()} = sections restant à lire, dans l'ordre du cours.
 */
public class CourseNotReadException extends RuntimeException {

    private final transient List<UnreadSection> unreadSections;

    public CourseNotReadException(List<UnreadSection> unreadSections) {
        super("Read every section of the course before taking the exam.");
        this.unreadSections = List.copyOf(unreadSections);
    }

    public List<UnreadSection> getUnreadSections() {
        return unreadSections;
    }

    /** Section non lue : numéro ({@code ?section=order} dans l'interface) et titre. */
    public record UnreadSection(int order, String title) {
    }
}
