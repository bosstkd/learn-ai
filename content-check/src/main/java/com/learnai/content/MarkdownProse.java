package com.learnai.content;

import com.learnai.markdown.ProseMarkdown;
import org.languagetool.markup.AnnotatedText;
import org.languagetool.markup.AnnotatedTextBuilder;

/**
 * Convertit le Markdown d'un cours en texte annoté LanguageTool : la prose est vérifiée, la syntaxe Markdown est
 * déclarée comme balisage (ignorée, les positions restent celles du fichier). Le découpage lui-même est
 * {@link ProseMarkdown} (source partagée avec le test de langue du backend {@code EnglishText} : une seule
 * implémentation) ; cette classe ne fait que l'adapter à {@link AnnotatedTextBuilder}.
 */
public final class MarkdownProse {

    /** Remplace un code ou une formule en ligne : un chiffre n'est ni un mot à épeler ni un nom à accorder. */
    static final String PLACEHOLDER = ProseMarkdown.PLACEHOLDER;

    private MarkdownProse() {
    }

    /** Texte annoté d'un document Markdown complet (cours). */
    public static AnnotatedText of(String markdown) {
        AnnotatedTextBuilder text = new AnnotatedTextBuilder();
        ProseMarkdown.parse(markdown, sink(text));
        return text.build();
    }

    /** Texte annoté d'un fragment sans structure (question, option, explication d'examen). */
    public static AnnotatedText inlineText(String fragment) {
        AnnotatedTextBuilder text = new AnnotatedTextBuilder();
        ProseMarkdown.inline(fragment, sink(text));
        return text.build();
    }

    private static ProseMarkdown.Sink sink(AnnotatedTextBuilder text) {
        return new ProseMarkdown.Sink() {
            @Override
            public void text(String value) {
                text.addText(value);
            }

            @Override
            public void markup(String original, String interpretAs) {
                if (interpretAs.isEmpty()) {
                    text.addMarkup(original);
                } else {
                    text.addMarkup(original, interpretAs);
                }
            }
        };
    }
}
