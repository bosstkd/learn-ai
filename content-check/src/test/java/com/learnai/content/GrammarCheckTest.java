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
    void subjectVerbAgreementMissedByLanguageToolIsFound() {
        assertThat(rules("The results was better than expected.")).contains(AgreementCheck.PLURAL_SUBJECT);
        assertThat(rules("These hidden layers has more parameters.")).contains(AgreementCheck.PLURAL_SUBJECT);
        assertThat(rules("Three models is enough for this test.")).contains(AgreementCheck.PLURAL_SUBJECT);
        assertThat(rules("Each training example have a label.")).contains(AgreementCheck.SINGULAR_SUBJECT);
        assertThat(rules("Every layer are initialised at random.")).contains(AgreementCheck.SINGULAR_SUBJECT);
        assertThat(rules("They has a validation set.")).contains(AgreementCheck.PRONOUN_SUBJECT);
        assertThat(rules("It are trained on a GPU.")).contains(AgreementCheck.PRONOUN_SUBJECT);
        assertThat(issues("The results was better than expected.")).anySatisfy(i -> {
            assertThat(i.covered()).isEqualTo("The results was");
            assertThat(i.category()).isEqualTo("GRAMMAR");
        });
    }

    /** Story #97 : le verbe n'a plus à suivre directement le sujet (adverbes, complément en « of »). */
    @Test
    void agreementIsCheckedAcrossAdverbsAndOfComplements() {
        assertThat(rules("These models often has a bias term.")).contains(AgreementCheck.PLURAL_SUBJECT);
        assertThat(rules("The weights of the hidden layer is updated at every step."))
                .contains(AgreementCheck.PLURAL_SUBJECT);
        assertThat(rules("This list of values are sorted first.")).contains(AgreementCheck.SINGULAR_SUBJECT);
        assertThat(rules("One of the models are overfitting.")).contains(AgreementCheck.SINGULAR_SUBJECT);
        assertThat(rules("Each of the layers have its own weights.")).contains(AgreementCheck.SINGULAR_SUBJECT);
        assertThat(rules("They usually has a validation set.")).contains(AgreementCheck.PRONOUN_SUBJECT);
        assertThat(issues("The weights of the hidden layer is updated.")).anySatisfy(i ->
                assertThat(i.covered()).isEqualTo("The weights of the hidden layer is"));
        // Accords corrects avec les mêmes constructions : rien.
        assertThat(rules("""
                These models often have a bias term. The weights of the hidden layer are updated at every step.
                This list of values is sorted first. One of the models is overfitting. Each of the layers has its
                own weights. They usually have a validation set. The number of layers is a hyperparameter.
                The output of the two layers is summed. It also has a bias.
                """)).noneMatch(r -> r.startsWith("LEARNAI_"));
    }

    /** Story #105 : sujets coordonnés par « and » et incises entre le sujet et le verbe. */
    @Test
    void agreementIsCheckedForCoordinatedSubjectsAndAcrossIncises() {
        assertThat(rules("The encoder and the decoder is trained together."))
                .contains(AgreementCheck.COORDINATED_SUBJECT);
        assertThat(rules("The weight and bias has to be initialised.")).contains(AgreementCheck.COORDINATED_SUBJECT);
        assertThat(rules("When the model and its tokenizer is saved, reload both."))
                .contains(AgreementCheck.COORDINATED_SUBJECT);
        assertThat(issues("The encoder and the decoder is trained together.")).anySatisfy(i ->
                assertThat(i.covered()).isEqualTo("The encoder and the decoder is"));
        assertThat(rules("The weights, after a few epochs, is stable.")).contains(AgreementCheck.PLURAL_SUBJECT);
        assertThat(rules("These models (trained on text) has a large vocabulary."))
                .contains(AgreementCheck.PLURAL_SUBJECT);
        assertThat(rules("These layers, which are large, has many parameters."))
                .contains(AgreementCheck.PLURAL_SUBJECT);
        assertThat(rules("This model, in practice, are too slow.")).contains(AgreementCheck.SINGULAR_SUBJECT);
        // Accords corrects avec les mêmes constructions : rien.
        assertThat(rules("""
                The encoder and the decoder are trained together. The weight and bias have to be initialised.
                Each feature and label is stored. The train and test split is random. The weights, after a few epochs, are stable. These models (trained on text)
                have a large vocabulary. This model, in practice, is too slow. The model trains and the loss is low.
                The mean and the variance of the data are computed.
                """)).noneMatch(r -> r.startsWith("LEARNAI_"));
    }

    @Test
    void correctAgreementIsNotReported() {
        assertThat(rules("""
                The results were better than expected. One of the results is wrong. Each example has a label.
                These layers have more parameters. Does it have a bias? Let it do the work. They are ready.
                The model that we trained is small. Every one of the weights is updated. It is fast.
                The number of the layers is a hyperparameter. As if it were new, the code runs.
                How many parameters does the layer have? What does attention let each token do?
                The path between two distant words is short. Counting events in many random trials is useful.
                An A/B test comparing two variants is common. The text in triple quotes is a docstring.
                """)).noneMatch(r -> r.startsWith("LEARNAI_"));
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
