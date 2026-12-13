package com.learnai.course;

import com.learnai.i18n.TranslationConsistency;
import com.learnai.i18n.TranslationConsistency.Report;
import java.util.ArrayList;
import java.util.List;

/**
 * Variante française d'un cours (story #128, pur) : fichier {@code i18n/fr/courses/<courseId>.md}, même format que
 * l'anglais (mêmes titres de blocs {@code ### Lesson summary} et {@code ### Key takeaways}, reconnus par le
 * découpage), découpée par {@link CourseMarkdown}. DIVERGENCES rejetées (identifiant cité) : nombre de sections, de
 * points clés d'une section ou de points du résumé différent, CODE des blocs différent (le code reste unique quelle
 * que soit la langue).
 */
public final class CourseTranslations {

    private CourseTranslations() {
    }

    /** Sections françaises (même ordre que l'anglais), résumé français, rapport. */
    public record French(List<CourseSection.Translation> sections, List<String> lessonSummary, Report report) {
    }

    public static French parse(String courseId, List<CourseSection> english, List<String> englishSummary,
                               String frenchMarkdown) {
        String scope = "course:" + courseId;
        List<CourseSection> french;
        List<String> summary;
        try {
            french = CourseMarkdown.split(courseId, frenchMarkdown);
            summary = CourseMarkdown.lessonSummary(courseId, frenchMarkdown);
        } catch (IllegalArgumentException e) {
            return new French(List.of(), List.of(), new Report(List.of(scope + ": " + e.getMessage()), List.of()));
        }
        Report report = TranslationConsistency.sameLength(scope, "sections",
                english.stream().map(CourseSection::title).toList(), french.stream().map(CourseSection::title).toList())
                .plus(TranslationConsistency.sameLength(scope + ".lessonSummary", "lesson summary points",
                        englishSummary, summary));
        List<CourseSection.Translation> translations = new ArrayList<>();
        if (report.consistent()) {
            List<String> errors = new ArrayList<>();
            for (int i = 0; i < english.size(); i++) {
                CourseSection e = english.get(i);
                CourseSection f = french.get(i);
                String key = scope + ".section:" + e.order();
                report = report.plus(TranslationConsistency.sameLength(key + ".keyTakeaways", "key takeaways",
                        e.keyTakeaways(), f.keyTakeaways()));
                if (!codeBlocks(e.markdown()).equals(codeBlocks(f.markdown()))) {
                    errors.add(key + ": code blocks differ between English and French");
                }
                translations.add(new CourseSection.Translation(f.title(), f.markdown(), f.keyTakeaways()));
            }
            report = report.plus(new Report(errors, List.of()));
        }
        return new French(translations, summary, report);
    }

    /** Blocs de code délimités d'un Markdown (ligne d'ouverture comprise), dans l'ordre (pur). */
    public static List<String> codeBlocks(String markdown) {
        List<String> blocks = new ArrayList<>();
        StringBuilder current = null;
        String fence = null;
        if (markdown == null) {
            return blocks;
        }
        for (String line : markdown.replace("\r\n", "\n").split("\n", -1)) {
            String trimmed = line.strip();
            if (fence == null && (trimmed.startsWith("```") || trimmed.startsWith("~~~"))) {
                fence = trimmed.substring(0, 3);
                current = new StringBuilder(trimmed).append('\n');
            } else if (fence != null && trimmed.startsWith(fence) && trimmed.replace(fence.substring(0, 1), "").isEmpty()) {
                blocks.add(current.toString());
                fence = null;
            } else if (fence != null) {
                current.append(line).append('\n');
            }
        }
        return blocks;
    }
}
