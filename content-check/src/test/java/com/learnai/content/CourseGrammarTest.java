package com.learnai.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Contrôle rédactionnel de tous les cours et examens (backend/src/main/resources) : grammaire, style, ponctuation
 * et orthographe en anglais britannique (LanguageTool), en plus des contrôles de langue du backend
 * ({@code EnglishText}). Procédure : docs/05-redaction-des-cours.md.
 */
class CourseGrammarTest {

    private static final Path RESOURCES = Path.of("src/test/resources");

    private static GrammarExceptions accepted;
    private static final List<String> unexpected = new ArrayList<>();
    private static final Set<Object> used = new HashSet<>();
    private static int checkedTexts;

    @BeforeAll
    static void checkEveryCourse() {
        accepted = GrammarExceptions.read(RESOURCES.resolve("vocabulary.txt"),
                RESOURCES.resolve("grammar-exceptions.txt"));
        Path content = CourseTexts.contentDir();
        for (String courseId : CourseTexts.courseIds(content)) {
            for (CourseTexts.Text text : CourseTexts.of(content, courseId)) {
                checkedTexts++;
                for (GrammarCheck.Issue issue : GrammarCheck.get().check(text.annotated(), text.source())) {
                    Object by = accepted.acceptedBy(courseId, issue);
                    if (by == null) {
                        unexpected.add(courseId + " (" + text.origin() + "): " + issue);
                    } else {
                        used.add(by);
                    }
                }
            }
        }
    }

    @Test
    void everyCourseAndExamPassesTheGrammarStyleAndSpellingCheck() {
        assertThat(CourseTexts.courseIds(CourseTexts.contentDir())).hasSizeGreaterThanOrEqualTo(25);
        assertThat(checkedTexts).isGreaterThan(25 * 10);
        assertThat(unexpected)
                .as("fix the text; for a false positive add a justified line to grammar-exceptions.txt, for a "
                        + "technical term a word to vocabulary.txt")
                .isEmpty();
    }

    @Test
    void everyVocabularyWordAndExceptionIsStillUsed() {
        List<Object> unused = new ArrayList<>();
        accepted.vocabulary().stream().filter(w -> !used.contains(w)).forEach(unused::add);
        accepted.entries().stream().filter(e -> !used.contains(e)).forEach(unused::add);
        assertThat(unused).as("remove from vocabulary.txt / grammar-exceptions.txt").isEmpty();
    }

    @Test
    void exceptionsNameExistingCoursesAndRules() {
        Set<String> courses = new HashSet<>(CourseTexts.courseIds(CourseTexts.contentDir()));
        Set<String> rules = GrammarCheck.get().ruleIds();
        for (GrammarExceptions.Entry entry : accepted.entries()) {
            assertThat(courses).as("course of " + entry).contains(entry.courseId());
            assertThat(rules).as("rule of " + entry).contains(entry.ruleId());
        }
        assertThat(rules).as("disabled rules must exist").containsAll(GrammarCheck.DISABLED_RULES.keySet());
    }
}
