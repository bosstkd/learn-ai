package com.learnai.content;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.languagetool.markup.AnnotatedText;
import org.languagetool.markup.AnnotatedTextBuilder;

/**
 * Convertit le Markdown d'un cours en texte annoté LanguageTool : la prose est vérifiée, la syntaxe Markdown est
 * déclarée comme balisage (ignorée, les positions restent celles du fichier). Code et formules deviennent un jeton
 * neutre ({@link #PLACEHOLDER}) pour que la phrase qui les entoure reste grammaticale (« the `fit` method » ->
 * « the 0 method ») ; un bloc de code ou un titre sépare les paragraphes.
 */
public final class MarkdownProse {

    /** Remplace un code ou une formule en ligne : un chiffre n'est ni un mot à épeler ni un nom à accorder. */
    static final String PLACEHOLDER = "0";

    private static final Pattern FENCE = Pattern.compile("^\\s{0,3}(`{3,}|~{3,})");
    private static final Pattern HEADING = Pattern.compile("^(#{1,6}\\s+)(.*?)(\\s*#*\\s*)$");
    private static final Pattern LIST_ITEM = Pattern.compile("^(\\s*(?:[-*+]|\\d+[.)])\\s+)(.*)$");
    private static final Pattern QUOTE = Pattern.compile("^(\\s*>\\s?)(.*)$");
    private static final Pattern TABLE_SEPARATOR = Pattern.compile("^\\s*\\|?\\s*:?-{3,}.*$");
    /**
     * Éléments en ligne : image, code, formule, lien (texte gardé, cible retirée), emphase (marqueurs retirés).
     */
    private static final Pattern INLINE = Pattern.compile(
            "(?<image>!\\[[^\\]]*]\\([^)]*\\))"
                    + "|(?<code>`[^`]+`)"
                    + "|(?<math>\\$[^$]+\\$)"
                    + "|(?<lineBreak>[ \\t]*\\n[ \\t]*)"
                    + "|(?<linkStart>\\[)(?=[^\\]]*]\\([^)]*\\))"
                    + "|(?<linkEnd>]\\([^)]*\\))"
                    + "|(?<strong>\\*\\*|__)"
                    + "|(?<em>(?<![\\w*])\\*(?=\\S)|(?<=\\S)\\*(?![\\w*]))");

    private MarkdownProse() {
    }

    /** Texte annoté d'un document Markdown complet (cours). */
    public static AnnotatedText of(String markdown) {
        AnnotatedTextBuilder text = new AnnotatedTextBuilder();
        // Paragraphe en cours (lignes de prose consécutives, suite d'un élément de liste comprise) : analysé d'un
        // bloc, car un code ou une formule en ligne peut s'étendre sur deux lignes.
        StringBuilder paragraph = new StringBuilder();
        String fence = null;
        boolean displayMath = false;
        for (String line : markdown.replace("\r\n", "\n").split("\n", -1)) {
            Matcher f = FENCE.matcher(line);
            if (fence != null) {
                if (f.find() && f.group(1).charAt(0) == fence.charAt(0) && f.group(1).length() >= fence.length()
                        && line.substring(f.end()).isBlank()) {
                    fence = null;
                }
                text.addMarkup(line + "\n");
                continue;
            }
            String trimmed = line.trim();
            if (displayMath || trimmed.startsWith("$$")) {
                // Formule centrée : un seul jeton neutre, rattaché à la phrase qui l'annonce (« is: $$...$$ »).
                flush(text, paragraph);
                boolean opens = !displayMath;
                boolean closes = opens ? trimmed.length() > 2 && trimmed.endsWith("$$") : trimmed.endsWith("$$");
                displayMath = !closes;
                text.addMarkup(line + "\n", opens ? PLACEHOLDER + (closes ? "\n" : "") : closes ? "\n" : "");
                continue;
            }
            Matcher heading = HEADING.matcher(line);
            Matcher item = LIST_ITEM.matcher(line);
            Matcher quote = QUOTE.matcher(line);
            if (f.find()) {
                flush(text, paragraph);
                fence = f.group(1);
                text.addMarkup(line + "\n", "\n\n");
            } else if (trimmed.isEmpty()) {
                flush(text, paragraph);
                text.addText(line + "\n");
            } else if (heading.matches()) {
                flush(text, paragraph);
                text.addMarkup(heading.group(1), "\n\n");
                inline(text, heading.group(2));
                text.addMarkup(heading.group(3) + "\n", "\n\n");
            } else if (trimmed.startsWith("|")) {
                flush(text, paragraph);
                table(text, line);
            } else if (item.matches()) {
                flush(text, paragraph);
                text.addMarkup(item.group(1), "\n\n");
                paragraph.append(item.group(2)).append('\n');
            } else if (quote.matches()) {
                flush(text, paragraph);
                text.addMarkup(quote.group(1));
                paragraph.append(quote.group(2)).append('\n');
            } else {
                paragraph.append(line).append('\n');
            }
        }
        flush(text, paragraph);
        return text.build();
    }

    private static void flush(AnnotatedTextBuilder text, StringBuilder paragraph) {
        if (paragraph.length() > 0) {
            String content = paragraph.toString();
            int start = content.length() - content.stripLeading().length();
            text.addMarkup(content.substring(0, start)); // indentation (suite d'un élément de liste)
            inline(text, content.substring(start));
            paragraph.setLength(0);
        }
    }

    /** Texte annoté d'un fragment sans structure (question, option, explication d'examen). */
    public static AnnotatedText inlineText(String fragment) {
        AnnotatedTextBuilder text = new AnnotatedTextBuilder();
        inline(text, fragment);
        return text.build();
    }

    /** Ligne de tableau : chaque cellule est un paragraphe à part ; la ligne de séparation est ignorée. */
    private static void table(AnnotatedTextBuilder text, String line) {
        if (TABLE_SEPARATOR.matcher(line).matches()) {
            text.addMarkup(line + "\n", "\n\n");
            return;
        }
        int start = 0;
        for (int i = 0; i <= line.length(); i++) {
            if (i == line.length() || line.charAt(i) == '|' && (i == 0 || line.charAt(i - 1) != '\\')) {
                if (i > start) {
                    inline(text, line.substring(start, i));
                }
                if (i < line.length()) {
                    text.addMarkup("|", "\n\n");
                }
                start = i + 1;
            }
        }
        text.addMarkup("\n", "\n\n");
    }

    private static void inline(AnnotatedTextBuilder text, String line) {
        Matcher m = INLINE.matcher(line);
        int last = 0;
        while (m.find()) {
            if (m.start() > last) {
                text.addText(line.substring(last, m.start()));
            }
            if (m.group("code") != null || m.group("math") != null) {
                text.addMarkup(m.group(), PLACEHOLDER);
            } else if (m.group("lineBreak") != null) {
                // Fin de ligne (espaces finaux = saut de ligne Markdown, indentation de la ligne suivante).
                text.addMarkup(m.group(), "\n");
            } else {
                text.addMarkup(m.group());
            }
            last = m.end();
        }
        if (last < line.length()) {
            text.addText(line.substring(last));
        }
    }
}
