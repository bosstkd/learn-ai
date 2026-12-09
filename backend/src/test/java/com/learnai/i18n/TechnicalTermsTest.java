package com.learnai.i18n;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Story #129 : dans chaque leçon française, chaque terme technique du glossaire est suivi du terme anglais entre
 * parenthèses à sa première occurrence uniquement.
 */
class TechnicalTermsTest {

    static final Path GLOSSARY = Path.of("src/main/resources/i18n/glossary-fr.txt");
    static final Path FRENCH_COURSES = Path.of("src/main/resources/i18n/fr/courses");
    static final Path ENGLISH_COURSES = Path.of("src/main/resources/courses");

    static TechnicalTerms glossary() throws IOException {
        return TechnicalTerms.parse(Files.readString(GLOSSARY, StandardCharsets.UTF_8));
    }

    private static final TechnicalTerms SAMPLE = TechnicalTerms.parse("""
            # commentaire
            réseau de neurones|réseaux de neurones = neural network
            classe = class|classes
            """);

    @Test
    void everyShippedFrenchLessonFollowsTheTechnicalTermsRule() throws IOException {
        TechnicalTerms terms = glossary();
        assertThat(terms.terms()).isNotEmpty();
        List<String> issues = new ArrayList<>();
        int lessons = 0;
        try (Stream<Path> files = Files.list(FRENCH_COURSES)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".md")).sorted().toList()) {
                String id = file.getFileName().toString().replaceAll("\\.md$", "");
                // Story #139 : glossaire + termes annotés par le traducteur dans cette leçon
                issues.addAll(terms.lessonIssues(id, Files.readString(file, StandardCharsets.UTF_8),
                        Files.readString(ENGLISH_COURSES.resolve(id + ".md"), StandardCharsets.UTF_8)));
                lessons++;
            }
        }
        assertThat(lessons).as("at least one French lesson is shipped").isPositive();
        assertThat(issues).isEmpty();
    }

    @Test
    void theFirstOccurrenceCarriesTheEnglishTermAndOnlyIt() {
        String ok = """
                # Titre

                ## Les réseaux de neurones

                Un réseau de neurones (neural network) apprend. Les réseaux de neurones apprennent aussi.
                Une classe (class) regroupe ; les classes héritent.
                """;
        assertThat(SAMPLE.issues("c", ok)).isEmpty();
        assertThat(SAMPLE.issues("c", ok.replace(" (neural network)", "")))
                .containsExactly("course:c: first \"réseau de neurones\" must be followed by (neural network)");
        assertThat(SAMPLE.issues("c", ok.replace("les classes héritent", "les classes (classes) héritent")))
                .containsExactly("course:c: \"classes\" repeats the English term after its first occurrence");
    }

    @Test
    void headingsCodeAndTheLessonSummaryAreIgnoredAndLineBreaksTolerated() {
        String md = """
                # Une classe

                ### Lesson summary

                - Une classe regroupe des données.

                ## Classes

                ```python
                # une classe sans parenthèses
                class A: pass
                ```

                Le mot `classe` en code. Une classe
                (class) commence ici ; puis une classe.
                """;
        assertThat(SAMPLE.issues("c", md)).isEmpty();
    }

    @Test
    void aMalformedGlossaryIsRejected() {
        assertThatThrownBy(() -> TechnicalTerms.parse("réseau de neurones"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static final String ENGLISH = """
            # Title

            ## Layers

            A neural network stacks layers. The stride moves the filter; the weights are learned.
            """;

    @Test
    void annotatedTermsAreHarvestedFromTheLessonWhenTheEnglishLessonUsesThem() {
        String fr = """
                # Titre

                ## Couches

                Un réseau de neurones (neural network) empile des **couches (layers)**. Le **pas (stride)** déplace
                le **filtre (filter)** ; les **poids (weights)** sont appris. Un **chat (cat)** n'est pas un terme.
                """;
        assertThat(TechnicalTerms.annotated(fr, ENGLISH)).extracting(TechnicalTerms.Term::french)
                .containsExactly(List.of("couches"), List.of("pas"), List.of("filtre"), List.of("poids"));
        assertThat(SAMPLE.lessonIssues("c", fr, ENGLISH)).isEmpty();
    }

    @Test
    void anAnnotatedTermMustBeAnnotatedAtItsFirstOccurrenceInItsLessonOnly() {
        String late = """
                # Titre

                ## Couches

                Les poids changent. Les **poids (weights)** sont appris, puis les poids (weights) convergent.
                """;
        assertThat(SAMPLE.lessonIssues("c", late, ENGLISH)).containsExactly(
                "course:c: first \"poids\" must be followed by (weights)",
                "course:c: \"poids\" repeats the English term after its first occurrence",
                "course:c: \"poids\" repeats the English term after its first occurrence");
        // la règle d'un terme annoté ne vaut que pour SA leçon : « pas » courant ailleurs ne compte pas
        assertThat(SAMPLE.issues("c", "## S\n\nCe n'est pas grave.\n")).isEmpty();
    }

    @Test
    void exclusionsAndNestedOccurrencesAreNotChecked() {
        TechnicalTerms terms = TechnicalTerms.parse("""
                analyse en composantes principales = principal component analysis
                !pas = stride
                """);
        String fr = """
                # Titre

                ## ACP

                L'**analyse en composantes principales (principal component analysis)** trouve les **composantes
                principales (principal components)**. Le **pas (stride)** compte ; ce n'est pas tout.
                """;
        String en = "## PCA\n\nPrincipal component analysis finds principal components. The stride.\n";
        assertThat(terms.excluded()).hasSize(1);
        assertThat(terms.lessonIssues("c", fr, en)).isEmpty();
    }
}
