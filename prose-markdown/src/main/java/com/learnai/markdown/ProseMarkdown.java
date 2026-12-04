package com.learnai.markdown;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Découpage UNIQUE du Markdown d'un cours en prose et balisage, partagé par les deux contrôles rédactionnels :
 * le test de langue du backend ({@code course/EnglishText}) et le contrôle grammatical LanguageTool du projet
 * {@code content-check} ({@code MarkdownProse}). Bibliothèque Maven autonome {@code prose-markdown/}
 * ({@code com.learnai:learn-ai-prose-markdown}, installée par {@code mvn install}) dont les deux projets dépendent :
 * aucune dépendance hors JDK, aucun chemin vers un autre projet.
 * <p>
 * Le texte est transmis à un {@link Sink} dans l'ordre du fichier, sans perte : {@code text} = prose à vérifier ;
 * {@code markup(original, interpretAs)} = syntaxe ou contenu non vérifié, lu comme {@code interpretAs}. Code et
 * formules deviennent un jeton neutre ({@link #PLACEHOLDER}) pour que la phrase qui les entoure reste correcte
 * (« the `fit` method » -> « the 0 method ») ; un bloc de code, un titre, une cellule de tableau ou un élément de
 * liste sépare les paragraphes ; la cible d'un lien et une image sont ignorées, le texte du lien est gardé.
 */
public final class ProseMarkdown {

    /** Remplace un code ou une formule en ligne : un chiffre n'est ni un mot à épeler ni un nom à accorder. */
    public static final String PLACEHOLDER = "0";

    /** Destination du découpage. */
    public interface Sink {

        /** Prose à vérifier. */
        void text(String text);

        /** Balisage ou contenu exclu {@code original}, à lire comme {@code interpretAs} (souvent vide). */
        void markup(String original, String interpretAs);

        default void markup(String original) {
            markup(original, "");
        }
    }

    private static final Pattern FENCE = Pattern.compile("^\\s{0,3}(`{3,}|~{3,})");
    private static final Pattern HEADING = Pattern.compile("^(#{1,6}\\s+)(.*?)(\\s*#*\\s*)$");
    private static final Pattern LIST_ITEM = Pattern.compile("^(\\s*(?:[-*+]|\\d+[.)])\\s+)(.*)$");
    private static final Pattern QUOTE = Pattern.compile("^(\\s*>\\s?)(.*)$");
    private static final Pattern TABLE_SEPARATOR = Pattern.compile("^\\s*\\|?\\s*:?-{3,}.*$");
    /** Éléments en ligne : image, code, formule, lien (texte gardé, cible retirée), emphase (marqueurs retirés). */
    private static final Pattern INLINE = Pattern.compile(
            "(?<image>!\\[[^\\]]*]\\([^)]*\\))"
                    + "|(?<code>`[^`]+`)"
                    + "|(?<math>\\$[^$]+\\$)"
                    + "|(?<lineBreak>[ \\t]*\\n[ \\t]*)"
                    + "|(?<linkStart>\\[)(?=[^\\]]*]\\([^)]*\\))"
                    + "|(?<linkEnd>]\\([^)]*\\))"
                    + "|(?<strong>\\*\\*|__)"
                    + "|(?<em>(?<![\\w*])\\*(?=\\S)|(?<=\\S)\\*(?![\\w*]))");

    private ProseMarkdown() {
    }

    /** Découpe un document Markdown complet (cours). */
    public static void parse(String markdown, Sink sink) {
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
                sink.markup(line + "\n");
                continue;
            }
            String trimmed = line.trim();
            if (displayMath || trimmed.startsWith("$$")) {
                // Formule centrée : un seul jeton neutre, rattaché à la phrase qui l'annonce (« is: $$...$$ »).
                flush(sink, paragraph);
                boolean opens = !displayMath;
                boolean closes = opens ? trimmed.length() > 2 && trimmed.endsWith("$$") : trimmed.endsWith("$$");
                displayMath = !closes;
                sink.markup(line + "\n", opens ? PLACEHOLDER + (closes ? "\n" : "") : closes ? "\n" : "");
                continue;
            }
            Matcher heading = HEADING.matcher(line);
            Matcher item = LIST_ITEM.matcher(line);
            Matcher quote = QUOTE.matcher(line);
            if (f.find()) {
                flush(sink, paragraph);
                fence = f.group(1);
                sink.markup(line + "\n", "\n\n");
            } else if (trimmed.isEmpty()) {
                flush(sink, paragraph);
                sink.text(line + "\n");
            } else if (heading.matches()) {
                flush(sink, paragraph);
                sink.markup(heading.group(1), "\n\n");
                inline(heading.group(2), sink);
                sink.markup(heading.group(3) + "\n", "\n\n");
            } else if (trimmed.startsWith("|")) {
                flush(sink, paragraph);
                table(sink, line);
            } else if (item.matches()) {
                flush(sink, paragraph);
                sink.markup(item.group(1), "\n\n");
                paragraph.append(item.group(2)).append('\n');
            } else if (quote.matches()) {
                flush(sink, paragraph);
                sink.markup(quote.group(1));
                paragraph.append(quote.group(2)).append('\n');
            } else {
                paragraph.append(line).append('\n');
            }
        }
        flush(sink, paragraph);
    }

    /** Prose lue d'un document complet : texte + interprétation du balisage (code -> « 0 »…). */
    public static String prose(String markdown) {
        StringBuilder out = new StringBuilder();
        parse(markdown, collector(out));
        return out.toString();
    }

    /** Prose lue d'un fragment sans structure (question, option, explication d'examen). */
    public static String inlineProse(String fragment) {
        StringBuilder out = new StringBuilder();
        inline(fragment, collector(out));
        return out.toString();
    }

    private static Sink collector(StringBuilder out) {
        return new Sink() {
            @Override
            public void text(String text) {
                out.append(text);
            }

            @Override
            public void markup(String original, String interpretAs) {
                out.append(interpretAs);
            }
        };
    }

    private static void flush(Sink sink, StringBuilder paragraph) {
        if (paragraph.length() > 0) {
            String content = paragraph.toString();
            int start = content.length() - content.stripLeading().length();
            sink.markup(content.substring(0, start)); // indentation (suite d'un élément de liste)
            inline(content.substring(start), sink);
            paragraph.setLength(0);
        }
    }

    /** Ligne de tableau : chaque cellule est un paragraphe à part ; la ligne de séparation est ignorée. */
    private static void table(Sink sink, String line) {
        if (TABLE_SEPARATOR.matcher(line).matches()) {
            sink.markup(line + "\n", "\n\n");
            return;
        }
        int start = 0;
        for (int i = 0; i <= line.length(); i++) {
            if (i == line.length() || line.charAt(i) == '|' && (i == 0 || line.charAt(i - 1) != '\\')) {
                if (i > start) {
                    inline(line.substring(start, i), sink);
                }
                if (i < line.length()) {
                    sink.markup("|", "\n\n");
                }
                start = i + 1;
            }
        }
        sink.markup("\n", "\n\n");
    }

    /** Découpe un fragment sans structure de bloc (éléments en ligne seulement). */
    public static void inline(String line, Sink sink) {
        Matcher m = INLINE.matcher(line);
        int last = 0;
        while (m.find()) {
            if (m.start() > last) {
                sink.text(line.substring(last, m.start()));
            }
            if (m.group("code") != null || m.group("math") != null) {
                sink.markup(m.group(), PLACEHOLDER);
            } else if (m.group("lineBreak") != null) {
                // Fin de ligne (espaces finaux = saut de ligne Markdown, indentation de la ligne suivante).
                sink.markup(m.group(), "\n");
            } else {
                sink.markup(m.group());
            }
            last = m.end();
        }
        if (last < line.length()) {
            sink.text(line.substring(last));
        }
    }
}
