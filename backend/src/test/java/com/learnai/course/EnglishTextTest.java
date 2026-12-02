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
}
