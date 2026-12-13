package com.learnai.glossary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.i18n.LocalizedText;
import com.learnai.i18n.TechnicalTerms;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Story #148 : exclusions du surlignage du glossaire par leçon (règles pures + fichier LIVRÉ utile). */
class HighlightExclusionsTest {

    private static final Glossary SMALL = Glossary.of(TechnicalTerms.parse("""
            classe|classes = class|classes
            jeton = token
            """), List.of(new Glossary.Definition("class", LocalizedText.of("A blueprint.", "Un modèle.")),
            new Glossary.Definition("token", LocalizedText.of("A piece of text.", "Un morceau de texte."))));

    @Test
    void aTermUsedInAnotherSenseIsNotHighlightedInThatLessonAndLanguageOnly() {
        HighlightExclusions exclusions = HighlightExclusions.parse("""
                # commentaire
                ml-eval | fr | classes | « classe » = catégorie d'un classifieur
                dl-cnn | all | class | catégorie d'image
                """, SMALL);
        List<String> lesson = List.of("Chaque jeton reçoit une classe.");
        List<Glossary.Entry> found = SMALL.termsIn(lesson, true);
        assertThat(found).extracting(Glossary.Entry::id).containsExactly("class", "token");
        assertThat(exclusions.filter("ml-eval", true, found)).extracting(Glossary.Entry::id).containsExactly("token");
        assertThat(exclusions.filter("ml-eval", false, found)).as("leçon anglaise : non exclue")
                .extracting(Glossary.Entry::id).containsExactly("class", "token");
        assertThat(exclusions.filter("other", true, found)).as("autre leçon").hasSize(2);
        assertThat(exclusions.filter("dl-cnn", false, found)).extracting(Glossary.Entry::id).containsExactly("token");
        assertThat(exclusions.filter("dl-cnn", true, found)).extracting(Glossary.Entry::id).containsExactly("token");
        assertThat(HighlightExclusions.none().all()).isEmpty();
        assertThat(HighlightExclusions.parse(null, SMALL).all()).isEmpty();
    }

    @Test
    void anInvalidExclusionRefusesTheStart() {
        assertThatThrownBy(() -> HighlightExclusions.parse("a | fr | tensor | x", SMALL))
                .hasMessageContaining("unknown glossary term");
        assertThatThrownBy(() -> HighlightExclusions.parse("a | de | class | x", SMALL))
                .hasMessageContaining("fr, en or all");
        assertThatThrownBy(() -> HighlightExclusions.parse("a | fr | class |  ", SMALL))
                .hasMessageContaining("reason");
        assertThatThrownBy(() -> HighlightExclusions.parse("a | fr | class", SMALL)).hasMessageContaining("expected");
        assertThatThrownBy(() -> HighlightExclusions.parse("A b | fr | class | x", SMALL))
                .hasMessageContaining("course id");
        assertThatThrownBy(() -> HighlightExclusions.parse("a | fr | class | x\na | en | classes | y", SMALL))
                .hasMessageContaining("already excluded");
    }

    /** Chaque exclusion livrée sert : sans elle, le terme serait surligné dans la leçon de chaque langue visée. */
    @Test
    void everyShippedExclusionRemovesATermReallyFoundInItsLesson() throws IOException {
        GlossaryCatalog catalog = new GlossaryCatalog("classpath:i18n/glossary-fr.txt",
                "classpath:glossary/definitions.json", new ObjectMapper());
        assertThat(catalog.highlightExclusions().all()).isNotEmpty();
        for (HighlightExclusions.Exclusion e : catalog.highlightExclusions().all()) {
            if (e.scope() != HighlightExclusions.Scope.FR) {
                assertThat(catalog.shipped().termsIn(List.of(read("courses/" + e.courseId() + ".md")), false))
                        .as(e + " : leçon anglaise").extracting(Glossary.Entry::id).contains(e.termId());
                assertThat(catalog.termsInLesson(e.courseId(), List.of(read("courses/" + e.courseId() + ".md")),
                        false)).extracting(Glossary.Entry::id).doesNotContain(e.termId());
            }
            if (e.scope() != HighlightExclusions.Scope.EN) {
                String fr = read("i18n/fr/courses/" + e.courseId() + ".md");
                assertThat(catalog.shipped().termsIn(List.of(fr), true)).as(e + " : leçon française")
                        .extracting(Glossary.Entry::id).contains(e.termId());
                assertThat(catalog.termsInLesson(e.courseId(), List.of(fr), true))
                        .extracting(Glossary.Entry::id).doesNotContain(e.termId());
            }
        }
    }

    private static String read(String path) throws IOException {
        try (InputStream in = HighlightExclusionsTest.class.getClassLoader().getResourceAsStream(path)) {
            assertThat(in).as(path).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
