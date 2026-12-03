package com.learnai.exam;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.course.CourseSection;
import java.util.List;
import org.junit.jupiter.api.Test;

class SectionRelevanceTest {

    private static CourseSection section(int order, String title, String text) {
        return new CourseSection(order, title, text, 50, 1, List.of("Remember the " + title.toLowerCase() + "."));
    }

    private static final List<CourseSection> SECTIONS = List.of(
            section(1, "Lists", "A list is an ordered, mutable sequence. Append items with append()."),
            section(2, "Dictionaries", "A dictionary maps unique keys to values. Assigning an existing key replaces its value; lookups by key are fast."),
            section(3, "Sets", "A set stores unique items without order; membership tests are fast."));

    private static final ExamDefinition.Question KEYS = ExamDefinition.Question.trueFalse("tf-keys",
            "Two entries of one dictionary can share the same key.", false,
            "Dictionary keys are unique: assigning an existing key replaces its value.");

    @Test
    void stemsAndDropsFunctionWords() {
        assertThat(SectionRelevance.terms("The dictionaries and the splitting of keys"))
                .containsExactlyInAnyOrder("dictionar", "splitt", "keys");
        assertThat(SectionRelevance.stem("training")).isEqualTo("train");
        assertThat(SectionRelevance.stem("uses")).isEqualTo("uses");
    }

    @Test
    void theSectionThatTeachesTheNotionIsRelevantTheOthersAreNot() {
        assertThat(SectionRelevance.isRelevant(KEYS, 2, SECTIONS)).isTrue();
        assertThat(SectionRelevance.isRelevant(KEYS, 1, SECTIONS)).isFalse();
        assertThat(SectionRelevance.isRelevant(KEYS, 4, SECTIONS)).as("no such section").isFalse();
        assertThat(SectionRelevance.isRelevant(KEYS, 0, SECTIONS)).isFalse();
    }

    @Test
    void usesTheCorrectOptionOrTheAcceptedAnswers() {
        ExamDefinition.Question choice = new ExamDefinition.Question("q", "Which collection keeps its items in order?",
                List.of(new ExamDefinition.Option("a", "A list"), new ExamDefinition.Option("b", "A set")), "a",
                "Lists keep the insertion order.");
        assertThat(SectionRelevance.questionTerms(choice)).contains("list", "order").doesNotContain("set");
        ExamDefinition.Question shortAnswer = ExamDefinition.Question.shortAnswer("s",
                "Which method adds an item at the end of a list?", List.of("append"), "It mutates the list.");
        assertThat(SectionRelevance.questionTerms(shortAnswer)).contains("append");
        assertThat(SectionRelevance.isRelevant(shortAnswer, 1, SECTIONS)).isTrue();
    }

    @Test
    void aSectionSharingFarFewerTermsThanTheClosestOneIsRejected() {
        // section 3 partage « unique » seulement ; la section 2 : dictionary, keys, unique, value, assign, exist...
        assertThat(SectionRelevance.scores(KEYS, SECTIONS)[2]).isPositive();
        assertThat(SectionRelevance.isRelevant(KEYS, 3, SECTIONS)).isFalse();
    }
}
