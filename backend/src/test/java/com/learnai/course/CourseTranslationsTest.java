package com.learnai.course;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.learnai.i18n.ContentLanguage;
import com.learnai.i18n.ContentLocale;
import com.learnai.i18n.TranslationConsistency;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Story #128 : variante française d'un cours : structure et code identiques, sinon rejet. */
class CourseTranslationsTest {

    private static final String KT = "\n### Key takeaways\n\n- One.\n- Two.\n- Three.\n";
    private static final String KT_FR = "\n### Key takeaways\n\n- Un.\n- Deux.\n- Trois.\n";
    private static final String CODE = "\n```python\nprint(1)\n```\n";

    private static final String EN = "# Course\n\n### Lesson summary\n\n- First idea.\n- Second idea.\n- Third idea.\n\n"
            + "## Intro\n\nHello." + CODE + KT + "\n## Next\n\nMore." + KT;
    private static final String FR = "# Cours\n\n### Lesson summary\n\n- Idée un.\n- Idée deux.\n- Idée trois.\n\n"
            + "## Introduction\n\nBonjour." + CODE + KT_FR + "\n## Suite\n\nPlus." + KT_FR;

    @AfterEach
    void close() {
        ContentLocale.close();
    }

    @Test
    void aConsistentFrenchCourseIsServedSectionBySection() {
        CourseContent content = CourseContent.of("c", EN, false).withFrench(FR);
        assertThat(content.getSections()).extracting(CourseSection::title).containsExactly("Intro", "Next");
        assertThat(content.source()).isEqualTo(EN);
        assertThat(content.getMarkdownText().fr()).isEqualTo(FR);

        ContentLocale.open(ContentLanguage.FR);
        assertThat(content.servedSections()).extracting(CourseSection::title).containsExactly("Introduction", "Suite");
        assertThat(content.servedSections().get(0).keyTakeaways()).containsExactly("Un.", "Deux.", "Trois.");
        assertThat(content.servedLessonSummary()).containsExactly("Idée un.", "Idée deux.", "Idée trois.");
        assertThat(ContentLocale.report().orElseThrow().fallback()).isFalse();
    }

    @Test
    void withoutFrenchTheEnglishSectionsAreServedAndFlagged() {
        CourseContent content = CourseContent.of("c", EN, false);
        ContentLocale.open(ContentLanguage.FR);
        assertThat(content.servedSections()).extracting(CourseSection::markdown).allMatch(m -> !m.isBlank());
        assertThat(ContentLocale.report().orElseThrow().fallbackFields())
                .contains("course:c.section:1.title", "course:c.section:2.markdown");
    }

    @Test
    void aDifferentNumberOfSectionsOrDifferentCodeIsRejected() {
        String missingSection = FR.substring(0, FR.indexOf("\n## Suite"));
        assertThatThrownBy(() -> CourseContent.of("c", EN, false).withFrench(missingSection))
                .isInstanceOf(TranslationConsistency.TranslationMismatchException.class)
                .hasMessageContaining("course:c: 2 sections in English, 1 in French");
        String otherCode = FR.replace("print(1)", "print(2)");
        assertThatThrownBy(() -> CourseContent.of("c", EN, false).withFrench(otherCode))
                .isInstanceOf(TranslationConsistency.TranslationMismatchException.class)
                .hasMessageContaining("course:c.section:1: code blocks differ");
        String fewerTakeaways = FR.replaceFirst("- Trois.\n", "");
        assertThatThrownBy(() -> CourseContent.of("c", EN, false).withFrench(fewerTakeaways))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
