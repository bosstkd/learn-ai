package com.learnai.markdown;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Découpage commun au test de langue (EnglishText) et au contrôle LanguageTool (content-check/MarkdownProse). */
class ProseMarkdownTest {

    @Test
    void codeMathLinksImagesAndTablesAreReadLikeTheGrammarCheckReadsThem() {
        String md = """
                ## The `fit` method

                Call **`fit`** on the [training set](https://fr.wikipedia.org/wiki/le-cours) with $x_i$ values.
                ![le schéma](assets/x.svg)

                ```python
                les_valeurs = [1, 2]
                ```

                | Name | Meaning |
                |------|---------|
                | `lr` | learning rate |

                $$
                y = ax + b
                $$
                """;
        String prose = ProseMarkdown.prose(md);
        assertThat(prose).contains("The 0 method").contains("Call 0 on the training set with 0 values.")
                .contains("learning rate").contains("Meaning")
                .doesNotContain("wikipedia").doesNotContain("schéma").doesNotContain("les_valeurs")
                .doesNotContain("y = ax").doesNotContain("**").doesNotContain("|");
    }

    @Test
    void theSinkReceivesTheWholeFileInOrder() {
        String md = "# Title\n\nSome *text* with `code`.\n\n```\nx\n```\n- item\n";
        StringBuilder original = new StringBuilder();
        List<String> texts = new ArrayList<>();
        ProseMarkdown.parse(md, new ProseMarkdown.Sink() {
            @Override
            public void text(String text) {
                original.append(text);
                texts.add(text);
            }

            @Override
            public void markup(String markup, String interpretAs) {
                original.append(markup);
            }
        });
        // Positions conservées : texte + balisage = fichier (fin de fichier : la dernière ligne vide comprise).
        assertThat(original.toString()).isEqualTo(md + "\n");
        assertThat(String.join("", texts)).contains("Title").contains("text").doesNotContain("code");
    }

    @Test
    void fragmentsOnlyHaveInlineElements() {
        assertThat(ProseMarkdown.inlineProse("# Which `dict` method returns a default?"))
                .isEqualTo("# Which 0 method returns a default?");
    }
}
