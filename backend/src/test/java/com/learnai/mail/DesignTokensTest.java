package com.learnai.mail;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Story #149 : le fichier de jetons partagé avec l'interface est lisible par le serveur, pour les deux thèmes. */
class DesignTokensTest {

    @Test
    void bothThemesShareTheSameTokensAndGiveEveryColourAValue() {
        DesignTokens tokens = DesignTokens.load();
        assertThat(tokens.theme("light")).isNotEmpty();
        assertThat(tokens.theme("dark").keySet()).isEqualTo(tokens.theme("light").keySet());
        for (String name : new String[] {"color-primary", "color-accent", "color-text", "color-background",
                "color-surface", "color-text-inverse", "color-header-text"}) {
            for (String theme : new String[] {"light", "dark"}) {
                assertThat(tokens.value(theme, name).orElse("")).as(theme + " " + name).matches("#[0-9a-f]{6}");
            }
        }
        assertThat(tokens.value("light", "gradient-primary").orElse("")).startsWith("linear-gradient(");
        assertThat(tokens.value("light", "color-primary")).isNotEqualTo(tokens.value("dark", "color-primary"));
        assertThat(tokens.value("light", "font-family-heading").orElse("")).contains("Space Grotesk");
    }
}
