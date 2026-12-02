package com.learnai.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Le contrôle détecte bien des fautes de grammaire, de style et d'orthographe (pas seulement des listes connues). */
class GrammarCheckTest {

    private static List<String> rules(String markdown) {
        return GrammarCheck.get().check(MarkdownProse.of(markdown), markdown).stream()
                .map(GrammarCheck.Issue::ruleId).toList();
    }

    private static List<GrammarCheck.Issue> issues(String markdown) {
        return GrammarCheck.get().check(MarkdownProse.of(markdown), markdown);
    }

    @Test
    void correctBritishProseHasNoIssue() {
        assertThat(issues("""
                ## Gradient descent

                The model **minimises** its loss: each step moves the weights in the direction that reduces the
                error the most. We normalise the features first, so that every one of them has the same scale.
                """)).isEmpty();
    }

    @Test
    void grammarMistakesThatNoWordListContainsAreFound() {
        assertThat(rules("This models are trained on a GPU.")).contains("THIS_NNS");
        assertThat(rules("She don't check the gradients.")).contains("HE_VERB_AGR");
        assertThat(rules("We could of used a larger batch.")).contains("MODAL_OF");
        assertThat(rules("It's weights are updated at every step.")).contains("IT_IS_2");
        assertThat(rules("A example shows the idea.")).contains("EN_A_VS_AN");
    }

    @Test
    void styleAndPunctuationAreChecked() {
        assertThat(rules("The model trains a small number of parameters.")).contains("SMALL_NUMBER_OF");
        assertThat(rules("In practice we use mini-batches.")).contains("MISSING_COMMA_AFTER_INTRODUCTORY_PHRASE");
    }

    @Test
    void spellingIsCheckedAgainstABritishDictionary() {
        List<GrammarCheck.Issue> found = issues("The optimiser updates the paramaters.");
        assertThat(found).anySatisfy(i -> {
            assertThat(i.spelling()).isTrue();
            assertThat(i.covered()).isEqualTo("paramaters");
        });
        assertThat(issues("The colour of the plot shows the behaviour of the model."))
                .noneMatch(GrammarCheck.Issue::spelling);
        assertThat(issues("The color of the plot shows the behavior of the model."))
                .anyMatch(GrammarCheck.Issue::spelling);
    }

    @Test
    void codeMathsAndLinksAreNotChecked() {
        assertThat(issues("""
                Call `optimzer.stepp()` to apply $\\nabla_\\theta L$ to the weigths, as the
                [documentation](https://example.org/documentaton) explains:

                ```python
                optimzer.stepp()  # this is code, not prose: speling is free here
                ```
                """)).extracting(GrammarCheck.Issue::covered).containsExactly("weigths");
    }
}
