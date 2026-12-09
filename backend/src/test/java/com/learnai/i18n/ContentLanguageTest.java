package com.learnai.i18n;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Story #128 : langue du contenu = compte, puis Accept-Language, puis anglais. */
class ContentLanguageTest {

    @Test
    void theAccountLocaleWinsOverTheBrowserHeader() {
        assertThat(ContentLanguage.resolve("fr", "en-GB,en;q=0.9")).isEqualTo(ContentLanguage.FR);
        assertThat(ContentLanguage.resolve("en", "fr-FR,fr;q=0.9")).isEqualTo(ContentLanguage.EN);
    }

    @Test
    void withoutAccountLocaleTheFirstSupportedAcceptLanguageIsUsed() {
        assertThat(ContentLanguage.resolve(null, "fr-CA,en;q=0.5")).isEqualTo(ContentLanguage.FR);
        assertThat(ContentLanguage.resolve(null, "de-DE,fr;q=0.8,en;q=0.5")).isEqualTo(ContentLanguage.FR);
        assertThat(ContentLanguage.resolve(null, "en;q=0.9,fr;q=0.95")).isEqualTo(ContentLanguage.FR);
        assertThat(ContentLanguage.resolve("", "en-US")).isEqualTo(ContentLanguage.EN);
    }

    @Test
    void englishIsTheLastResort() {
        assertThat(ContentLanguage.resolve(null, null)).isEqualTo(ContentLanguage.EN);
        assertThat(ContentLanguage.resolve(null, "de-DE,es;q=0.5")).isEqualTo(ContentLanguage.EN);
        assertThat(ContentLanguage.resolve(null, "fr;q=0")).isEqualTo(ContentLanguage.EN);
        assertThat(ContentLanguage.resolve(null, "*")).isEqualTo(ContentLanguage.EN);
        assertThat(ContentLanguage.resolve(null, ";;;not a header")).isEqualTo(ContentLanguage.EN);
        assertThat(ContentLanguage.resolve("de", null)).isEqualTo(ContentLanguage.EN);
    }

    @org.junit.jupiter.api.Test
    void theExplicitInterfaceLanguageComesFirst() {
        assertThat(ContentLanguage.resolve("fr", "en", "en")).isEqualTo(ContentLanguage.FR);
        assertThat(ContentLanguage.resolve("en", "fr", "fr")).isEqualTo(ContentLanguage.EN);
        assertThat(ContentLanguage.resolve("de", "fr", "en")).isEqualTo(ContentLanguage.FR);
        assertThat(ContentLanguage.resolve(null, null, "fr")).isEqualTo(ContentLanguage.FR);
    }
}
