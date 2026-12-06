package com.learnai.course;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class EnglishTextTest {

    private static final String ENGLISH = """
            ## Vectors

            A **vector** is an ordered list of numbers. In machine learning, each data point is represented as a
            vector of features, and the model learns how to map it to a prediction. This is why you need to be
            comfortable with the basic operations.

            ```python
            # le code n'est pas contrôlé : les identifiants peuvent être dans une autre langue
            les_valeurs = [1, 2, 3]
            ```

            The norm is $\\lVert v \\rVert$ and `pour` is ignored inside inline code.
            """;

    @Test
    void englishProseWithForeignCodeAndMathIsAccepted() {
        assertThat(EnglishText.problems(ENGLISH)).isEmpty();
    }

    @Test
    void frenchSentenceIsDetectedEvenWithoutCommonWordsOfTheOldList() {
        String text = ENGLISH + "\nCe chapitre explique ainsi comment entraîner un modèle sans effort.\n";
        assertThat(EnglishText.problems(text)).anySatisfy(p -> assertThat(p).startsWith("non-English letter"))
                .anySatisfy(p -> assertThat(p).contains("ce", "ainsi"));
    }

    @Test
    void textWithoutAccentsButNotInEnglishIsDetected() {
        String spanish = "## Datos\n\nLos modelos para datos grandes son muy lentos con una sola GPU, pero el "
                + "entrenamiento por lotes ayuda mucho cuando hay muchos ejemplos y poca memoria disponible hoy.\n";
        assertThat(EnglishText.problems(spanish)).isNotEmpty();
        String unknown = "## Daten\n\n" + "Wort ".repeat(40);
        assertThat(EnglishText.problems(unknown)).anySatisfy(p -> assertThat(p).startsWith("too few English"));
    }

    private static java.util.List<String> problemsOf(String sentence) {
        return EnglishText.problems(ENGLISH + "\n" + sentence + "\n");
    }

    @Test
    void commonEnglishMistakesAreDetected() {
        assertThat(problemsOf("We recieve the data and seperate it.")).anySatisfy(p -> assertThat(p)
                .startsWith("misspelt words").contains("recieve -> receive", "seperate -> separate"));
        assertThat(problemsOf("The model learns the the weights.")).anySatisfy(p -> assertThat(p)
                .startsWith("repeated word").contains("the the"));
        assertThat(problemsOf("It is a example of an model.")).anySatisfy(p -> assertThat(p)
                .startsWith("article mismatch").contains("a example", "an model"));
        assertThat(problemsOf("We normalise the inputs, then the outputs are normalized.")).anySatisfy(p -> assertThat(p)
                .startsWith("mixed British/American spelling").contains("normalise/normalize"));
        assertThat(problemsOf("The colour of a point and the color of a line.")).anySatisfy(p -> assertThat(p)
                .contains("colour/color"));
    }

    @Test
    void correctEnglishIsNotFlagged() {
        String text = "An hour is enough to train a unique model on a user dataset: an n-gram model, a k-fold split, "
                + "an LLM and a GPU. The exercise is precise and otherwise wise; we normalise inputs and optimise the "
                + "loss. Results are shown in Smith et al. and vice versa. I know that that works. "
                + "A one-hot vector is an `int` array, and an `__init__.py` file marks a package.";
        assertThat(problemsOf(text)).isEmpty();
    }

    @Test
    void declaredExceptionsAreIgnoredForThatTextOnly() {
        String text = ENGLISH + "\nThe Paris school calls this the cours magistral, a lecture format.\n";
        assertThat(EnglishText.problems(text)).anySatisfy(p -> assertThat(p).contains("cours"));
        assertThat(EnglishText.problems(text, java.util.Set.of("cours"))).isEmpty();
        assertThat(EnglishText.problems(ENGLISH + "\nWe recieve it.\n", java.util.Set.of("Recieve"))).isEmpty();
    }

    @Test
    void exceptionsFileIsReadPerCourse() {
        assertThat(EnglishText.exceptionsFor("no-such-course")).isEmpty();
        assertThat(EnglishText.exceptions()).allSatisfy((course, words) -> assertThat(words).isNotEmpty());
    }

    /** Dette « découpage en double » : liens, images, tableaux et emphase lus comme par content-check. */
    @Test
    void theMarkdownIsSplitByTheSharedParser() {
        String text = ENGLISH + "\nSee the [course notes](https://fr.example.org/le-cours-pour-vous) and the table.\n"
                + "![Le schéma des données](assets/schema.svg)\n\n| Term | Meaning |\n|---|---|\n| `lr` | the step size |\n";
        assertThat(EnglishText.problems(text)).isEmpty();
        assertThat(EnglishText.prose(text)).isEqualTo(com.learnai.markdown.ProseMarkdown.prose(text))
                .doesNotContain("schéma").doesNotContain("pour");
    }

    // --- Story #115 : contrôle appliqué aux textes gérés en ligne ---

    @Test
    void issuesArePrefixedByTheirPartAndShortTextsSkipTheProportionOfEnglishWords() {
        assertThat(EnglishText.issues("any", "course", ENGLISH, false)).isEmpty();
        assertThat(EnglishText.issues("any", "flashcard x", "What is a tensor?\nAn array.", true)).isEmpty();
        assertThat(EnglishText.issues("any", "flashcard x", "What is a tensor?\nAn array.", false))
                .singleElement().asString().startsWith("flashcard x: too few English function words");
        assertThat(EnglishText.issues("any", "exam", "Le modèle est entraîné avec les données.", true))
                .isNotEmpty().allSatisfy(issue -> assertThat(issue).startsWith("exam: "));
        assertThat(EnglishText.issues("any", "course", "  ", false)).isEmpty();
    }
}
