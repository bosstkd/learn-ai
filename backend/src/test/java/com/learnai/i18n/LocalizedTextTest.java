package com.learnai.i18n;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Story #128 : repli sur l'anglais, jamais de valeur vide, indicateur par champ. */
class LocalizedTextTest {

    @AfterEach
    void close() {
        ContentLocale.close();
    }

    @Test
    void theFrenchVariantIsServedWhenPresent() {
        LocalizedText text = LocalizedText.of("Hello", "Bonjour");
        assertThat(text.resolve(ContentLanguage.FR)).isEqualTo(new LocalizedText.Resolved("Bonjour",
                ContentLanguage.FR, false));
        assertThat(text.resolve(ContentLanguage.EN).text()).isEqualTo("Hello");
    }

    @Test
    void englishIsServedWithAFallbackFlagWhenFrenchIsMissing() {
        for (LocalizedText text : List.of(LocalizedText.of("Hello"), new LocalizedText("Hello", "  "))) {
            LocalizedText.Resolved resolved = text.resolve(ContentLanguage.FR);
            assertThat(resolved.text()).isEqualTo("Hello");
            assertThat(resolved.language()).isEqualTo(ContentLanguage.EN);
            assertThat(resolved.fallback()).isTrue();
        }
        assertThat(LocalizedText.of("Hello").resolve(ContentLanguage.EN).fallback()).isFalse();
    }

    @Test
    void theCanonicalFormOfAnEnglishOnlyTextIsTheFormerString() {
        assertThat(LocalizedText.of("Hello").toString()).isEqualTo("Hello");
        assertThat(LocalizedList.of(List.of("a", "b")).toString()).isEqualTo(List.of("a", "b").toString());
        assertThat(LocalizedText.of("Hello", "Bonjour").toString()).isNotEqualTo("Hello");
    }

    @Test
    void storedValuesOfBothFormatsAreRead() {
        assertThat(LocalizedText.stored("Hi")).isEqualTo(LocalizedText.of("Hi"));
        assertThat(LocalizedText.stored(new org.bson.Document("en", "Hi").append("fr", "Salut")))
                .isEqualTo(LocalizedText.of("Hi", "Salut"));
        assertThat(LocalizedText.stored(42)).isNull();
    }

    @Test
    void eachServedFieldCarriesItsFallbackIndicatorEvenInAPartialTranslation() {
        ContentLocale.open(ContentLanguage.FR);
        assertThat(ContentLocale.text("course:c.title", LocalizedText.of("Title", "Titre"))).isEqualTo("Titre");
        assertThat(ContentLocale.text("course:c.section:1.markdown", LocalizedText.of("Body"))).isEqualTo("Body");
        assertThat(ContentLocale.list("question:q.acceptedAnswers", LocalizedList.of(List.of("x"))))
                .containsExactly("x");
        ContentLocale.Report report = ContentLocale.report().orElseThrow();
        assertThat(report.language()).isEqualTo("fr");
        assertThat(report.fallback()).isTrue();
        assertThat(report.fallbackFields()).containsExactly("course:c.section:1.markdown", "question:q.acceptedAnswers");
        assertThat(report.fields()).isEqualTo(3);
    }

    @Test
    void englishRequestsNeverFallBackAndNoContextMeansEnglish() {
        assertThat(ContentLocale.text("k", LocalizedText.of("Body", "Corps"))).isEqualTo("Body");
        assertThat(ContentLocale.report()).isEmpty();
        ContentLocale.open(ContentLanguage.EN);
        ContentLocale.text("k", LocalizedText.of("Body"));
        assertThat(ContentLocale.report().orElseThrow().fallback()).isFalse();
    }

    @Test
    void aFailingLanguageLookupServesEnglishInsteadOfAnError() {
        ContentLocale.open(() -> {
            throw new IllegalStateException("database down");
        });
        assertThat(ContentLocale.text("k", LocalizedText.of("Body", "Corps"))).isEqualTo("Body");
        assertThat(ContentLocale.language()).isEqualTo(ContentLanguage.EN);
    }
}
