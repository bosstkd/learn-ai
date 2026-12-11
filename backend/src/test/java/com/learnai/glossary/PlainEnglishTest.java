package com.learnai.glossary;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Story #47 : les définitions du glossaire restent en anglais simple (niveau B1). */
class PlainEnglishTest {

    private static final List<String> TERMS = List.of("neural network", "parameter", "hyperparameter");

    @Test
    void aShortEverydayDefinitionIsPlain() {
        assertThat(PlainEnglish.issues("A small unit of text read by a language model.", TERMS)).isEmpty();
        assertThat(PlainEnglish.issues(
                "A value set before training, such as the learning rate. It is not learnt from data.", TERMS)).isEmpty();
    }

    @Test
    void longSentencesAndTooManySentencesAreRefused() {
        String longSentence = "A model that " + "reads the words one by one and ".repeat(5) + "stops.";
        assertThat(PlainEnglish.issues(longSentence, TERMS)).anyMatch(i -> i.startsWith("a sentence of"));
        assertThat(PlainEnglish.issues("One. Two words. Three words here.", TERMS))
                .anyMatch(i -> i.startsWith("3 sentences"));
    }

    @Test
    void academicVocabularyIsRefusedButGlossaryTermsAndCommonLongWordsAreAccepted() {
        String academic = "A probabilistic characterisation of heterogeneous observations.";
        assertThat(PlainEnglish.issues(academic, TERMS)).singleElement().asString()
                .startsWith("too many long words: probabilistic, characterisation, heterogeneous");
        assertThat(PlainEnglish.difficultWords("Hyperparameters and parameters are everything.", TERMS))
                .as("terme du glossaire (pluriel compris) et mot B1 courant").isEmpty();
    }

    @Test
    void formalWordsLatinAbbreviationsAndCodeAreRefused() {
        assertThat(PlainEnglish.issues("A list of numbers, thereby a vector.", TERMS))
                .anyMatch(i -> i.startsWith("formal words: thereby"));
        assertThat(PlainEnglish.issues("A container of values, e.g. a list.", TERMS))
                .anyMatch(i -> i.startsWith("abbreviation \"e.g.\""));
        assertThat(PlainEnglish.sentences("A container of values, e.g. a list.")).hasSize(1);
        assertThat(PlainEnglish.issues("The result of `x @ y`.", TERMS))
                .anyMatch(i -> i.startsWith("code or formula"));
    }

    @Test
    void syllablesAreEstimated() {
        assertThat(PlainEnglish.syllables("model")).isEqualTo(2);
        assertThat(PlainEnglish.syllables("table")).isEqualTo(2);
        assertThat(PlainEnglish.syllables("rate")).isEqualTo(1);
        assertThat(PlainEnglish.syllables("heterogeneous")).isGreaterThanOrEqualTo(4);
    }

    @Test
    void everyShippedDefinitionIsInPlainEnglish() {
        Glossary shipped = new GlossaryCatalog("classpath:i18n/glossary-fr.txt",
                "classpath:glossary/definitions.json", new ObjectMapper()).glossary();
        List<String> forms = PlainEnglish.formsOf(shipped);
        for (Glossary.Entry e : shipped.entries()) {
            assertThat(PlainEnglish.issues(e.definition().en(), forms)).as(e.term() + " : " + e.definition().en())
                    .isEmpty();
        }
    }
}
