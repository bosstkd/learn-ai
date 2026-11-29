package com.learnai.course;

/**
 * Section courte d'un cours : titre + contenu Markdown (sans le titre).
 * {@code readingMinutes} est estimé à {@value CourseMarkdown#WORDS_PER_MINUTE} mots par minute.
 */
public record CourseSection(int order, String title, String markdown, int wordCount, int readingMinutes) {
}
