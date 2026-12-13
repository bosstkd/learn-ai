package com.learnai.exam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.flashcard.Flashcard;
import com.learnai.flashcard.FlashcardSeeder;
import com.learnai.i18n.ContentLanguage;
import com.learnai.i18n.ContentLocale;
import com.learnai.i18n.ContentTranslations;
import com.learnai.i18n.TranslationConsistency;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * Story #128 : variantes françaises des examens : un jeu de données DIVERGENT volontaire
 * ({@code src/test/resources/i18n-divergent/fr/exams/python-basics.json} : 3 choix au lieu de 4, autre bonne réponse,
 * réponses acceptées vides) est rejeté à l'import avec les identifiants fautifs ; un jeu cohérent est rattaché et servi.
 */
class ExamTranslationsTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final PathMatchingResourcePatternResolver RESOLVER = new PathMatchingResourcePatternResolver();

    @AfterEach
    void close() {
        ContentLocale.close();
    }

    @Test
    void aDeliberatelyDivergentFrenchDatasetIsRejectedAtImportWithTheFaultyIds() {
        ContentTranslations divergent = new ContentTranslations(RESOLVER, "classpath*:i18n-divergent/fr");
        assertThatThrownBy(() -> new ExamCatalog(JSON, RESOLVER, "classpath*:exams/python-basics.json", divergent))
                .isInstanceOf(TranslationConsistency.TranslationMismatchException.class)
                .hasMessageContaining("exam:python-basics/types: 4 choices in English, 3 in French")
                .hasMessageContaining("exam:python-basics/range: correct answer c in English, d in French")
                .hasMessageContaining("exam:python-basics/docstring: acceptedAnswers empty in French");
    }

    @Test
    void aConsistentFrenchDatasetIsAttachedServedAndFeedsTheFlashcards(@TempDir Path dir) throws Exception {
        ExamDefinition english = new ExamCatalog(JSON, RESOLVER, "classpath*:exams/python-basics.json")
                .find("python-basics").orElseThrow();
        Map<?, ?> file = JSON.readValue(RESOLVER.getResource("classpath:exams/python-basics.json").getInputStream(),
                Map.class);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> questions = (List<Map<String, Object>>) file.get("questions");
        questions.forEach(q -> {
            if ("why".equals(q.get("id"))) { // énoncé non traduit : anglais servi, signalé
                q.remove("prompt");
            } else {
                q.put("prompt", "FR " + q.get("prompt"));
            }
            if (q.get("acceptedAnswers") != null) {
                q.put("acceptedAnswers", List.of("réponse"));
            }
        });
        Path exams = Files.createDirectories(dir.resolve("fr/exams"));
        JSON.writeValue(exams.resolve("python-basics.json").toFile(), file);

        ExamCatalog catalog = new ExamCatalog(JSON, RESOLVER, "classpath*:exams/python-basics.json",
                new ContentTranslations(RESOLVER, "file:" + dir.resolve("fr")));
        ExamDefinition exam = catalog.find("python-basics").orElseThrow();
        ExamDefinition.Question types = exam.questions().stream().filter(q -> q.id().equals("types")).findFirst()
                .orElseThrow();
        ExamDefinition.Question docstring = exam.questions().stream().filter(q -> q.id().equals("docstring"))
                .findFirst().orElseThrow();
        assertThat(types.prompt()).doesNotStartWith("FR"); // l'anglais reste la référence
        assertThat(catalog.missingTranslations()).contains("exam:python-basics/why.prompt");

        ContentLocale.open(ContentLanguage.FR);
        assertThat(types.servedPrompt()).startsWith("FR ");
        assertThat(exam.questions().stream().filter(q -> q.id().equals("why")).findFirst().orElseThrow()
                .servedPrompt()).isEqualTo(english.questions().stream().filter(q -> q.id().equals("why"))
                .findFirst().orElseThrow().prompt());
        assertThat(ContentLocale.report().orElseThrow().fallbackFields()).contains("question:why.prompt");
        // une bonne réponse dans l'une ou l'autre langue est acceptée ; la réponse montrée est celle de la langue
        assertThat(docstring.accepts("réponse")).isTrue();
        assertThat(docstring.accepts("docstring")).isTrue();
        assertThat(docstring.servedExpectedAnswer()).isEqualTo("réponse");
        // même structure (identifiants, bonne réponse) : la variante ne change que les textes
        assertThat(types.correctOptionId()).isEqualTo(english.questions().get(0).correctOptionId());

        // la question stockée garde les deux langues ; son empreinte change (nouvelle version du fichier)
        ExamQuestion stored = ExamQuestion.of("python-basics", 0, types);
        assertThat(stored.promptText().fr()).startsWith("FR ");
        assertThat(stored.toQuestion()).isEqualTo(types);
        assertThat(stored.fingerprint()).isNotEqualTo(ExamQuestion.of("python-basics", 0,
                english.questions().get(0)).fingerprint());
        Flashcard card = FlashcardSeeder.cardsOf(exam).get(0);
        assertThat(card.frontText().fr()).startsWith("FR ");
        assertThat(card.front()).doesNotStartWith("FR");
    }

    @Test
    void anEnglishOnlyQuestionKeepsTheFingerprintItHadBeforeTheStory() throws Exception {
        ExamDefinition exam = new ExamCatalog(JSON, RESOLVER, "classpath*:exams/python-basics.json")
                .find("python-basics").orElseThrow();
        for (ExamQuestion q : ExamQuestion.bankOf(exam)) {
            assertThat(q.fingerprint()).isEqualTo(q.legacyFingerprint());
        }
    }

    @Test
    void aTranslatedChoiceThatTheEnglishDoesNotHaveIsRejectedAtPublication() {
        ExamDefinition.Question q = new ExamDefinition.Question("q", "Prompt?", List.of(
                new ExamDefinition.Option("a", "A"), new ExamDefinition.Option("b", "B")), "a", "Because.")
                .withFr(new ExamDefinition.Translation("Question ?", List.of(new ExamDefinition.Option("a", "A"),
                        new ExamDefinition.Option("b", "B"), new ExamDefinition.Option("z", "Z")), null, null));
        TranslationConsistency.Report report = ExamTranslations.check("exam:c", List.of(q));
        assertThat(report.errors()).containsExactly("exam:c/q: 2 choices in English, 3 in French");
        assertThat(report.missing()).containsExactly("exam:c/q.explanation");
    }
}
