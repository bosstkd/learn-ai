package com.learnai.i18n;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.learnai.i18n.TranslationConsistency.QuestionShape;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Story #128 : validateur de cohérence entre langues (rejet avec identifiant, manquants signalés). */
class TranslationConsistencyTest {

    private static QuestionShape choice(String id, List<String> options, String correct, String prompt) {
        return new QuestionShape(id, "CHOICE", options, correct, false, List.of(), Map.of("prompt", prompt == null
                ? "" : prompt));
    }

    private static QuestionShape shortAnswer(String id, List<String> accepted) {
        return new QuestionShape(id, "SHORT_ANSWER", List.of(), null, true, accepted, Map.of("prompt", "P"));
    }

    @Test
    void aConsistentTranslationPassesAndReportsMissingTextsWithoutBlocking() {
        TranslationConsistency.Report report = TranslationConsistency.questions("exam:c",
                List.of(choice("q1", List.of("a", "b"), "a", "Prompt"), shortAnswer("q2", List.of("x"))),
                List.of(choice("q1", List.of("b", "a"), "a", null), shortAnswer("q2", List.of("y"))));
        assertThat(report.consistent()).isTrue();
        assertThat(report.missing()).containsExactly("exam:c/q1.prompt");
        assertThat(report.requireConsistent()).isSameAs(report);
    }

    @Test
    void aDifferentNumberOfQuestionsIsRejectedWithTheId() {
        TranslationConsistency.Report report = TranslationConsistency.questions("exam:c",
                List.of(choice("q1", List.of("a", "b"), "a", "P"), choice("q2", List.of("a", "b"), "a", "P")),
                List.of(choice("q1", List.of("a", "b"), "a", "P")));
        assertThat(report.errors()).anyMatch(e -> e.contains("exam:c: 2 questions in English, 1 in French"))
                .anyMatch(e -> e.contains("exam:c/q2: missing from the French data"));
    }

    @Test
    void aDifferentNumberOfChoicesOrADifferentCorrectAnswerIsRejected() {
        TranslationConsistency.Report report = TranslationConsistency.questions("exam:c",
                List.of(choice("q1", List.of("a", "b", "c"), "a", "P"), choice("q2", List.of("a", "b"), "a", "P")),
                List.of(choice("q1", List.of("a", "b"), "a", "P"), choice("q2", List.of("a", "b"), "b", "P")));
        assertThat(report.errors()).containsExactly("exam:c/q1: 3 choices in English, 2 in French",
                "exam:c/q2: correct answer a in English, b in French");
        assertThatThrownBy(report::requireConsistent)
                .isInstanceOf(TranslationConsistency.TranslationMismatchException.class)
                .hasMessageContaining("exam:c/q1").hasMessageContaining("exam:c/q2");
    }

    @Test
    void emptyAcceptedAnswersInAProvidedLanguageAreRejected() {
        TranslationConsistency.Report report = TranslationConsistency.questions("recall:c",
                List.of(shortAnswer("q1", List.of("x"))), List.of(shortAnswer("q1", List.of(" "))));
        assertThat(report.errors()).containsExactly("recall:c/q1: acceptedAnswers empty in French");
    }

    @Test
    void anUnknownIdIsRejected() {
        TranslationConsistency.Report report = TranslationConsistency.questions("exam:c",
                List.of(choice("q1", List.of("a", "b"), "a", "P")), List.of(choice("zz", List.of("a", "b"), "a", "P")));
        assertThat(report.errors()).contains("exam:c/zz: unknown question (not in English)");
    }

    @Test
    void listsOfDifferentLengthsAreRejected() {
        assertThat(TranslationConsistency.sameLength("course:c", "sections", List.of("A", "B"), List.of("A"))
                .errors()).containsExactly("course:c: 2 sections in English, 1 in French");
        assertThat(TranslationConsistency.sameLength("course:c", "sections", List.of("A"), null).missing())
                .containsExactly("course:c");
    }
}
