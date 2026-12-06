package com.learnai.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Story #114 : contrôle rédactionnel (LanguageTool, anglais britannique) des cours GÉRÉS EN LIGNE, qui ne sont pas
 * dans les fichiers livrés : {@code scripts/online-content-check.py} écrit leur export
 * ({@code GET /api/admin/courses/{id}/export}) au format des fichiers dans un dossier puis lance ce test avec
 * {@code -Dlearnai.online.dir=<dossier>} (défaut : l'exemple {@code src/test/resources/online-sample}, pour que la
 * chaîne reste testée à chaque build). Seul le vocabulaire technique commun est accepté (pas d'exception par cours).
 */
class OnlineContentGrammarTest {

    private static final Path RESOURCES = Path.of("src/test/resources");

    @Test
    void everyExportedOnlineCoursePassesTheGrammarStyleAndSpellingCheck() {
        Path dir = Path.of(System.getProperty("learnai.online.dir", "src/test/resources/online-sample"));
        GrammarExceptions vocabulary = GrammarExceptions.read(RESOURCES.resolve("vocabulary.txt"),
                RESOURCES.resolve("grammar-exceptions.txt"));
        List<String> courses = CourseTexts.courseIds(dir);
        assertThat(courses).as("exported courses in " + dir).isNotEmpty();
        List<String> issues = new ArrayList<>();
        int checked = 0;
        for (String courseId : courses) {
            for (CourseTexts.Text text : CourseTexts.of(dir, courseId)) {
                checked++;
                for (GrammarCheck.Issue issue : GrammarCheck.get().check(text.annotated(), text.source())) {
                    if (vocabulary.acceptedBy(courseId, issue) == null) {
                        issues.add(courseId + " (" + text.origin() + "): " + issue);
                    }
                }
            }
        }
        System.out.println("Online content check: " + courses.size() + " course(s), " + checked + " text(s), "
                + issues.size() + " issue(s).");
        issues.forEach(i -> System.out.println("ISSUE " + i));
        assertThat(checked).isGreaterThan(courses.size());
        assertThat(issues).as("fix the course online, export it again and re-run the check").isEmpty();
    }
}
