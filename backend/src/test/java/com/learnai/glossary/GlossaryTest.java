package com.learnai.glossary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.course.EnglishText;
import com.learnai.i18n.LocalizedText;
import com.learnai.i18n.TechnicalTerms;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Story #140 : glossaire (règles pures) et contenu LIVRÉ (toutes les définitions, en anglais correct et en français). */
class GlossaryTest {

    private static final TechnicalTerms TERMS = TechnicalTerms.parse("""
            # commentaire
            !statistique = statistic
            réseau de neurones|réseaux de neurones = neural network
            jeton = token
            régularisation = regularisation|regularization
            """);

    private static Glossary.Definition def(String term) {
        return new Glossary.Definition(term, LocalizedText.of("Definition of " + term + ".", "Définition."));
    }

    private static final Glossary SMALL = Glossary.of(TERMS,
            List.of(def("neural network"), def("token"), def("regularisation")));

    @Test
    void searchIsByEnglishTermIgnoringCasePluralAndSpelling() {
        assertThat(SMALL.search("Neural Networks")).extracting(Glossary.Entry::id).containsExactly("neural-network");
        assertThat(SMALL.search("regularization")).extracting(Glossary.Entry::id).containsExactly("regularisation");
        assertThat(SMALL.search("tok")).extracting(Glossary.Entry::frenchTerm).containsExactly("jeton");
        assertThat(SMALL.search("network")).extracting(Glossary.Entry::id).containsExactly("neural-network");
        assertThat(SMALL.search("")).hasSize(3);
        assertThat(SMALL.search(null)).extracting(Glossary.Entry::term)
                .as("story #142 : vide = tout, ordre alphabétique").containsExactly("neural network", "regularisation", "token");
        assertThat(SMALL.search("réseau")).as("recherche par terme ANGLAIS seulement").isEmpty();
        assertThat(SMALL.find("tokens")).map(Glossary.Entry::term).contains("token");
        assertThat(SMALL.find("neural-network")).isPresent();
        assertThat(SMALL.find("statistic")).as("exclusion : pas une entrée").isEmpty();
    }

    @Test
    void exactMatchesComeBeforePrefixAndContainedMatches() {
        TechnicalTerms terms = TechnicalTerms.parse("""
                ensemble de test = test set
                test = test
                attestation = attest
                """);
        Glossary g = Glossary.of(terms, List.of(def("test set"), def("test"), def("attest")));
        assertThat(g.search("test")).extracting(Glossary.Entry::term).containsExactly("test", "test set", "attest");
    }

    @Test
    void everyTermNeedsExactlyOneDefinitionAndEveryDefinitionATerm() {
        assertThatThrownBy(() -> Glossary.of(TERMS, List.of(def("neural network"), def("token"))))
                .hasMessageContaining("without definition: regularisation");
        assertThatThrownBy(() -> Glossary.of(TERMS, List.of(def("neural network"), def("token"),
                def("regularisation"), def("tensor")))).hasMessageContaining("without a glossary term");
        assertThatThrownBy(() -> Glossary.of(TERMS, List.of(def("neural network"), def("token"), def("token"))))
                .hasMessageContaining("defined twice");
        assertThatThrownBy(() -> Glossary.of(TERMS, List.of(def("neural network"), def("token"),
                new Glossary.Definition("regularisation", LocalizedText.of(null, "Seulement en français.")))))
                .hasMessageContaining("without English definition");
    }

    @Test
    void theShippedGlossaryDefinesEveryTermInCorrectEnglishAndInFrench() {
        Glossary shipped = new GlossaryCatalog("classpath:i18n/glossary-fr.txt",
                "classpath:glossary/definitions.json", new ObjectMapper()).glossary();
        assertThat(shipped.entries()).hasSizeGreaterThanOrEqualTo(60);
        for (Glossary.Entry e : shipped.entries()) {
            assertThat(e.definition().fr()).as(e.term() + " : définition française").isNotBlank();
            assertThat(e.definition().fr()).as(e.term()).isNotEqualTo(e.definition().en());
            assertThat(EnglishText.issues("glossary", "definition of " + e.term(), e.definition().en(), true))
                    .as(e.term()).isEmpty();
            assertThat(e.definition().en()).as(e.term()).endsWith(".");
        }
    }

    @Test
    void termsUsedInTheProseOfACourseAreFoundWholeWordsIgnoringCaseAndPluralButNotInCode() {
        assertThat(SMALL.termsIn(List.of("Each **Token** feeds two Neural Networks.")).stream()
                .map(Glossary.Entry::term)).containsExactly("neural network", "token");
        assertThat(SMALL.termsIn(List.of("Tokenizers split text.\n```python\ntoken = 1\n```\nDone.")).stream()
                .map(Glossary.Entry::term)).as("mot entier, blocs de code ignorés").isEmpty();
        assertThat(SMALL.termsIn(List.of("Call `token()` here.", "un réseau de neurones (neural network)")).stream()
                .map(Glossary.Entry::term)).as("code en ligne ignoré ; annotation anglaise d'une leçon française")
                .containsExactly("neural network");
        assertThat(SMALL.termsIn(List.of("Use regularization.")).stream().map(Glossary.Entry::term))
                .as("toutes les formes anglaises").containsExactly("regularisation");
        assertThat(SMALL.termsIn(null)).isEmpty();
    }

    @Test
    void storyOneFortyFiveFrenchFormsCountOnlyInAFrenchLesson() {
        List<String> lesson = List.of("Chaque jeton passe dans deux réseaux de neurones.");
        assertThat(SMALL.termsIn(lesson)).as("leçon anglaise : formes anglaises seules").isEmpty();
        assertThat(SMALL.termsIn(lesson, true)).extracting(Glossary.Entry::term)
                .as("leçon française : terme français reconnu (pluriel compris)")
                .containsExactly("neural network", "token");
        assertThat(SMALL.termsIn(List.of("Un réseau de neurones."), true)).extracting(Glossary.Entry::id)
                .containsExactly("neural-network");
        assertThat(SMALL.find("token").orElseThrow().frenchForms()).containsExactly("jeton");
        assertThat(SMALL.find("neural network").orElseThrow().frenchForms())
                .containsExactly("réseau de neurones", "réseaux de neurones");
    }

    private static Glossary.Entry online(List<String> en, List<String> fr, String definition) {
        return Glossary.Entry.of(en, fr, LocalizedText.of(definition, null));
    }

    @Test
    void storyOneFortyFiveOnlineTermsAreAddedOrReplaceShippedOnes() {
        Glossary served = SMALL.withOnline(List.of(
                online(List.of("token", "tokens"), List.of("jeton", "unité lexicale"), "Edited definition."),
                online(List.of("embedding"), List.of("plongement"), "A vector that represents a token.")));
        assertThat(served.entries()).extracting(Glossary.Entry::term)
                .containsExactly("embedding", "neural network", "regularisation", "token");
        assertThat(served.origin("token")).isEqualTo(Glossary.Origin.EDITED);
        assertThat(served.origin("embedding")).isEqualTo(Glossary.Origin.ONLINE);
        assertThat(served.origin("neural-network")).isEqualTo(Glossary.Origin.FILE);
        assertThat(served.find("token").orElseThrow().definition().en()).isEqualTo("Edited definition.");
        assertThat(served.search("embed")).extracting(Glossary.Entry::id).containsExactly("embedding");
        assertThat(SMALL.entries()).as("glossaire livré inchangé").hasSize(3);
        assertThat(SMALL.withOnline(List.of(online(List.of("tensor", "neural networks"), List.of("tenseur"),
                "Clash."))).entries()).as("saisie devenue invalide ignorée").hasSize(3);
    }

    @Test
    void storyOneFortyFiveOnlineInputIsValidated() {
        assertThat(SMALL.problems(online(List.of("embedding"), List.of("plongement"), "A vector."), null)).isEmpty();
        assertThat(SMALL.problems(online(List.of("token"), List.of("jeton"), "Again."), null))
                .containsEntry("englishForms", Glossary.Problem.TERM_EXISTS);
        assertThat(SMALL.problems(online(List.of("token"), List.of("jeton"), "Edited."), "token")).isEmpty();
        assertThat(SMALL.problems(online(List.of("tokens2"), List.of("jeton"), "Edited."), "token"))
                .containsEntry("englishForms", Glossary.Problem.RENAMED);
        assertThat(SMALL.problems(online(List.of("tensor", "Neural Networks"), List.of("tenseur"), "A."), null))
                .containsEntry("englishForms", Glossary.Problem.FORM_USED);
        assertThat(SMALL.problems(online(List.of("tensor", "tensor"), List.of("tenseur"), "A."), null))
                .containsEntry("englishForms", Glossary.Problem.DUPLICATE);
        Glossary.Entry empty = new Glossary.Entry("", "", List.of(), null, null, List.of());
        assertThat(SMALL.problems(empty, null)).containsEntry("englishForms", Glossary.Problem.REQUIRED)
                .containsEntry("frenchForms", Glossary.Problem.REQUIRED)
                .containsEntry("definitionEn", Glossary.Problem.REQUIRED);
        assertThat(SMALL.problems(online(List.of("tensor"), List.of("tenseur"), "x".repeat(601)), null))
                .containsEntry("definitionEn", Glossary.Problem.TOO_LONG);
        assertThat(SMALL.problems(online(List.of("t".repeat(81)), List.of("tenseur"), "A."), null))
                .containsEntry("englishForms", Glossary.Problem.TOO_LONG);
    }
}
