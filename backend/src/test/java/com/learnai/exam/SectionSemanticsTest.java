package com.learnai.exam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.learnai.course.CourseSection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SectionSemanticsTest {

    private static CourseSection section(int order, String title, String text) {
        return new CourseSection(order, title, text, 50, 1, List.of());
    }

    /**
     * Cours « collections » : la section 3 (ensembles) CITE les dictionnaires et leurs clés en passant, sans les
     * enseigner ; la section 2 les enseigne. Un autre cours parle aussi de dictionnaires (vocabulaire associé).
     */
    private static Map<String, List<CourseSection>> corpus() {
        Map<String, List<CourseSection>> corpus = new LinkedHashMap<>();
        corpus.put("collections", List.of(
                section(1, "Lists", "A list is an ordered mutable sequence. Append items to the end of a list, "
                        + "slice a list by index, sort a list in place. Lists keep insertion order and allow "
                        + "duplicate items."),
                section(2, "Dictionaries", "A dictionary maps each key to a value. Keys are unique: assigning "
                        + "an existing key replaces the stored value. A lookup by key is fast because the "
                        + "dictionary hashes the key. Iterate over keys, values or key value pairs."),
                section(3, "Sets", "A set stores unique items without order. Membership tests on a set are "
                        + "fast; union, intersection and difference combine two sets. Unlike a dictionary, a set "
                        + "keeps no values next to its unique keys.")));
        corpus.put("json", List.of(
                section(1, "Objects", "A JSON object maps each key to a value, like a dictionary: keys are "
                        + "strings and each key appears once. Parsing JSON returns a dictionary of values."),
                section(2, "Arrays", "A JSON array is an ordered sequence of values, like a list. Arrays keep "
                        + "order and may contain duplicate items.")));
        corpus.put("maths", List.of(
                section(1, "Vectors", "A vector has a magnitude and a direction; the dot product of two vectors "
                        + "measures their alignment."),
                section(2, "Matrices", "A matrix multiplies a vector to transform it; matrix multiplication "
                        + "composes transformations.")));
        return corpus;
    }

    private static final ExamDefinition.Question KEYS = ExamDefinition.Question.trueFalse("tf-keys",
            "Assigning a value to an existing key of a dictionary keeps both values.", false,
            "Dictionary keys are unique: assigning an existing key replaces the stored value.");

    @Test
    void theSectionThatTeachesTheNotionIsTheClosestInMeaning() {
        SectionSemantics semantics = SectionSemantics.of(corpus());
        double[] sims = semantics.similarities(KEYS, "collections");
        assertThat(sims).hasSize(3);
        assertThat(semantics.rankOf(KEYS, "collections", 2)).isEqualTo(1);
        assertThat(sims[1]).isGreaterThan(sims[0]).isGreaterThan(sims[2]);
    }

    @Test
    void aSectionThatOnlyCitesTheNotionIsRejectedWhereTheWordCountAcceptsIt() {
        List<CourseSection> sections = corpus().get("collections");
        // mots communs : la section 3 cite dictionary / key / value / unique => le contrôle par mots l'accepte
        assertThat(SectionRelevance.isRelevant(KEYS, 3, sections)).isTrue();
        // sens : elle est loin de la section qui enseigne la notion
        assertThat(ExamQualityTest.isCloseInMeaning(SectionSemantics.of(corpus()), KEYS, "collections", 3))
                .isFalse();
        assertThat(ExamQualityTest.isCloseInMeaning(SectionSemantics.of(corpus()), KEYS, "collections", 2))
                .isTrue();
    }

    @Test
    void projectsTextWithoutSharedWordsThroughRelatedTerms() {
        SectionSemantics semantics = SectionSemantics.of(corpus());
        // « hashes » n'apparaît que dans la section 2 : la requête s'en rapproche sans mot « dictionary »
        double[] sims = semantics.similarities("How does a lookup hash its key?", "collections");
        assertThat(sims[1]).isGreaterThan(sims[0]).isGreaterThan(sims[2]);
    }

    @Test
    void jacobiDiagonalisesASymmetricMatrix() {
        double[][] a = {{2, 1}, {1, 2}};
        double[][] v = {{1, 0}, {0, 1}};
        double[] values = SectionSemantics.jacobi(a, v);
        assertThat(java.util.Arrays.stream(values).sorted().toArray()).containsExactly(new double[]{1, 3},
                org.assertj.core.data.Offset.offset(1e-9));
        // A.v = lambda.v pour chaque colonne
        for (int c = 0; c < 2; c++) {
            double x = v[0][c];
            double y = v[1][c];
            assertThat(2 * x + y).isCloseTo(values[c] * x, org.assertj.core.data.Offset.offset(1e-9));
            assertThat(x + 2 * y).isCloseTo(values[c] * y, org.assertj.core.data.Offset.offset(1e-9));
        }
    }

    @Test
    void refusesAnUnknownCourse() {
        assertThatThrownBy(() -> SectionSemantics.of(corpus()).similarities(KEYS, "nope"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
