package com.learnai.content;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class MarkdownProseTest {

    private static String plain(String markdown) {
        return MarkdownProse.of(markdown).getPlainText();
    }

    @Test
    void markdownSyntaxIsRemovedAndCodeOrMathsBecomeAPlaceholder() {
        String text = plain("""
                # Title

                ## Section **one**

                The `fit` method uses $x^2$ and a [link](https://example.org).
                - first *item* with `code
                  over two lines`
                1. second item
                > quoted text

                | Name | Use |
                |---|---|
                | Adam | optimiser |

                $$
                y = \\frac{1}{2}
                $$

                ```python
                hidden_code = True
                ```
                """);
        assertThat(text).contains("Section one").contains("The 0 method uses 0 and a link.")
                .contains("first item with 0").contains("second item").contains("quoted text")
                .contains("Adam").contains("optimiser")
                .doesNotContain("**").doesNotContain("example.org").doesNotContain("hidden_code")
                .doesNotContain("frac").doesNotContain("|").doesNotContain("#");
    }

    @Test
    void positionsStayThoseOfTheSourceFile() {
        String source = "Some `code` and a speling mistake.";
        var issue = GrammarCheck.get().check(MarkdownProse.of(source), source).get(0);
        assertThat(issue.covered()).isEqualTo("speling");
    }

    @Test
    void examFragmentsAreReadInline() {
        assertThat(MarkdownProse.inlineText("Use `df.mean()` for **each** column").getPlainText())
                .isEqualTo("Use 0 for each column");
    }
}
