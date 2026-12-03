package com.learnai.course;

import java.util.List;

/**
 * Section courte d'un cours : titre + contenu Markdown (sans le titre ni l'encadré final).
 * {@code readingMinutes} est estimé à {@value CourseMarkdown#WORDS_PER_MINUTE} mots par minute (points clés
 * compris). {@code keyTakeaways} (story #26) : les {@value CourseMarkdown#MIN_KEY_TAKEAWAYS} à
 * {@value CourseMarkdown#MAX_KEY_TAKEAWAYS} points clés qui terminent la section (Markdown en ligne), extraits du
 * bloc {@code ### Key takeaways} ; {@code null} (document ancien) = liste vide.
 */
public record CourseSection(int order, String title, String markdown, int wordCount, int readingMinutes,
                            List<String> keyTakeaways) {

    @org.springframework.data.annotation.PersistenceCreator
    public CourseSection {
        keyTakeaways = keyTakeaways == null ? List.of() : List.copyOf(keyTakeaways);
    }

    /** Section sans points clés (tests, documents antérieurs à la story #26). */
    public CourseSection(int order, String title, String markdown, int wordCount, int readingMinutes) {
        this(order, title, markdown, wordCount, readingMinutes, List.of());
    }
}
