package com.learnai.course;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

class CourseMarkdownTest {

    @Test
    void splitsOnLevelTwoHeadingsAndIgnoresThePreamble() {
        List<CourseSection> sections = CourseMarkdown.split("c", """
                # Course title

                Intro ignored.

                ## First part
                Hello **world**.

                ### Sub heading
                More text.

                ## Second part ##
                Bye.
                """);

        assertThat(sections).extracting(CourseSection::order, CourseSection::title)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(1, "First part"),
                        org.assertj.core.groups.Tuple.tuple(2, "Second part"));
        assertThat(sections.get(0).markdown()).isEqualTo("Hello **world**.\n\n### Sub heading\nMore text.\n");
        assertThat(sections.get(1).markdown()).isEqualTo("Bye.\n");
    }

    @Test
    void headingsInsideFencedCodeBlocksDoNotStartASection() {
        List<CourseSection> sections = CourseMarkdown.split("c", """
                ## Only section
                ```python
                ## a Python comment
                x = 1
                ```
                ~~~
                ## still code
                ~~~
                """);

        assertThat(sections).hasSize(1);
        assertThat(sections.get(0).markdown()).contains("## a Python comment", "## still code");
    }

    @Test
    void countsWordsAndReadingTime() {
        assertThat(CourseMarkdown.countWords("Hello, world! `x = 1` | --- ##")).isEqualTo(4);
        assertThat(CourseMarkdown.readingMinutes(1)).isEqualTo(1);
        assertThat(CourseMarkdown.readingMinutes(200)).isEqualTo(1);
        assertThat(CourseMarkdown.readingMinutes(201)).isEqualTo(2);
        assertThat(CourseMarkdown.readingMinutes(CourseMarkdown.MAX_SECTION_WORDS)).isLessThanOrEqualTo(5);

        CourseSection section = CourseMarkdown.split("c", "## Two words\n" + "word ".repeat(398)).get(0);
        assertThat(section.wordCount()).isEqualTo(400);
        assertThat(section.readingMinutes()).isEqualTo(2);
    }

    @Test
    void rejectsSectionsLongerThan800Words() {
        String ok = "## Title\n" + "word ".repeat(CourseMarkdown.MAX_SECTION_WORDS - 1);
        assertThat(CourseMarkdown.split("c", ok).get(0).wordCount()).isEqualTo(800);

        assertThatThrownBy(() -> CourseMarkdown.split("c", ok + " extra"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("801 words");
    }

    @Test
    void rejectsContentWithoutSectionsOrWithAnEmptySection() {
        assertThatThrownBy(() -> CourseMarkdown.split("c", "# Title\nNo sections."))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CourseMarkdown.split("c", "## Empty\n\n## Next\ntext"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Empty");
    }

    @Test
    void practiceTimeCountsCodeExamplesButNotPlainTextBlocks() {
        String md = """
                # Course

                ## One

                Text.

                ```python
                print("a")
                ```

                ```text
                a
                ```

                ## Two

                ~~~bash
                ```python
                echo "a fence inside another one is not a block"
                ```
                ~~~

                ```
                untagged output
                ```
                """;
        var sections = CourseMarkdown.split("c", md);
        assertThat(CourseMarkdown.codeExamples(sections.get(0).markdown())).isEqualTo(1);
        assertThat(CourseMarkdown.codeExamples(sections.get(1).markdown())).isEqualTo(1);
        assertThat(CourseMarkdown.practiceMinutes(sections)).isEqualTo(2 * CourseMarkdown.PRACTICE_MINUTES_PER_CODE_BLOCK);
        CourseContent content = new CourseContent("c", sections);
        assertThat(content.getPracticeMinutes()).isEqualTo(4);
        assertThat(content.getDurationMinutes()).isEqualTo(CourseMarkdown.totalMinutes(sections));
    }
}
