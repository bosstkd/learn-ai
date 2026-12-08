package com.learnai.exam;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.exam.ExamDefinition.Option;
import com.learnai.exam.ExamDefinition.Question;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Story #112 : une reformulation proche d'une question est détectée, pas seulement l'énoncé identique. */
class PromptSimilarityTest {

    private static Question choice(String prompt, String answer) {
        return new Question("q", prompt, List.of(new Option("a", answer), new Option("b", "Something unrelated")),
                "a", "Because.");
    }

    @Test
    void theSameQuestionWithItsWordsInAnotherOrderIsAParaphrase() {
        assertThat(PromptSimilarity.paraphrase(
                choice("What does ReLU return for a negative input?", "0"),
                choice("For a negative input, what does ReLU return?", "1"))).isPresent();
        assertThat(PromptSimilarity.paraphrase(
                choice("How do you read the value stored under the key 'name' in a dictionary d?", "d['name']"),
                choice("In a dictionary d, how do you read the value that is stored under the key 'name'?", "d.name")))
                .isPresent();
    }

    @Test
    void otherWordsForTheSameAnswerAreAParaphrase() {
        // « return » / « output », « negative input » / « input is negative » : peu de termes communs, même réponse.
        Question exam = choice("What does ReLU return for a negative input?", "0");
        Question reworded = choice("What does ReLU output when its input is negative?", "Zero");
        assertThat(PromptSimilarity.paraphrase(exam, reworded)).get().asString().contains("same answer");
        assertThat(PromptSimilarity.paraphrase(reworded, exam)).isPresent(); // symétrique
        assertThat(PromptSimilarity.paraphrase(
                choice("Why should you standardise features before running k-means?", "Distances depend on scale"),
                choice("Before running k-means, why is it worth putting the features on one scale?",
                        "Because distances depend on the scale"))).isPresent();
        Question shortAnswer = Question.shortAnswer("s", "Which built-in function gives the length of a list?",
                List.of("len"), "Because.");
        assertThat(PromptSimilarity.paraphrase(shortAnswer,
                choice("Which built-in function returns how long a list is?", "`len()`"))).isPresent();
    }

    @Test
    void aTrueOrFalseStatementWithTheTermsOfTheQuestionIsAParaphrase() {
        Question exam = choice("What does ReLU return for a negative input?", "0");
        assertThat(PromptSimilarity.paraphrase(
                Question.trueFalse("t", "ReLU returns zero for a negative input.", true, "Yes."), exam))
                .get().asString().contains("same wording");
        assertThat(PromptSimilarity.paraphrase(
                Question.trueFalse("t", "ReLU returns one for negative inputs.", false, "No."), exam)).isPresent();
    }

    @Test
    void neighbouringQuestionsOfTheShippedBanksAreNotParaphrases() {
        // Paires les plus proches des banques livrées : même sujet, connaissance différente.
        assertThat(PromptSimilarity.paraphrase(
                choice("If `scores = [0.75, 0.84, 0.92, 0.88]`, what does `scores[1:3]` return?", "[0.84, 0.92]"),
                choice("With `scores = [0.75, 0.84, 0.925, 0.88]`, which item does `scores[-1]` return?", "0.88")))
                .isEmpty();
        assertThat(PromptSimilarity.paraphrase(choice("What does ReLU return for a negative input?", "0"),
                Question.trueFalse("t", "The gradient of ReLU is zero for negative inputs.", true, "Yes."))).isEmpty();
        assertThat(PromptSimilarity.paraphrase(choice("Why version datasets?", "To reproduce results"),
                choice("How do immutable snapshots version a dataset?", "Each change creates a new snapshot")))
                .isEmpty();
        // Même réponse mais question sans rapport : pas une paraphrase.
        assertThat(PromptSimilarity.paraphrase(choice("What is the dot product of (1, 2) and (3, 4)?", "11"),
                choice("With `W = [[1, 2], [0, 1]]` and `x = [3, 4]`, what is `W @ x`?", "`[11, 4]`"))).isEmpty();
    }

    @Test
    void termsIgnoreCaseFunctionWordsAndSimpleEndings() {
        assertThat(PromptSimilarity.terms("What are the Returned values of the functions?"))
                .containsExactlyInAnyOrder("return", "valu", "function");
        assertThat(PromptSimilarity.terms("zero or 0, two or 2")).containsExactlyInAnyOrder("0", "2");
        assertThat(PromptSimilarity.jaccard(java.util.Set.of(), java.util.Set.of())).isZero();
    }
}
