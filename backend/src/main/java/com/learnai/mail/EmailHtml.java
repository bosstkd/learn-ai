package com.learnai.mail;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Story #152 : version HTML des emails, aux couleurs de la charte v2, en THÈME CLAIR UNIQUEMENT. Toutes les couleurs,
 * dégradés, polices et rayons viennent du fichier de jetons PARTAGÉ avec l'interface ({@link DesignTokens},
 * {@code design-tokens.json} généré depuis {@code frontend/src/styles/tokens.css}) et sont écrits EN STYLES INLINE
 * (les clients de messagerie ignorent les feuilles de style et les variables CSS) : jamais de {@code var(--},
 * jamais de couleur en dur ici. Le texte (version texte brut de l'email, déjà traduite) est repris tel quel :
 * paragraphes séparés par une ligne vide, liens rendus cliquables, un lien seul sur son paragraphe = bloc de lien,
 * un code seul (jeton de secours) = bloc à police fixe. Pur, sans état ; HTML échappé.
 */
public final class EmailHtml {

    /** Seul thème des emails (beaucoup de clients forcent ou inversent les couleurs d'un thème sombre). */
    public static final String THEME = "light";
    /** Nom de l'application dans l'en-tête (marque, identique dans toutes les langues). */
    public static final String BRAND = "learn AI";

    /** Jetons employés : tous obligatoires dans le fichier partagé (sinon IllegalStateException au chargement). */
    static final List<String> TOKENS = List.of("color-background", "color-surface", "color-text", "color-text-muted",
            "color-border", "color-primary", "color-primary-soft", "color-primary-strong", "color-header-text",
            "color-header-muted", "gradient-header", "gradient-header-start", "color-code-background",
            "color-code-text", "font-family-base", "font-family-heading", "font-family-mono", "radius-lg",
            "radius-md", "radius-sm");

    /** Largeur du contenu ; Outlook pour Windows (moteur Word) ignore max-width : table fantôme de cette largeur. */
    public static final int CONTENT_WIDTH = 600;
    /**
     * Story #159 : polices imposées à Outlook pour Windows (moteur Word), qui ne parcourt pas la pile de polices et
     * retombe sur Times New Roman si la première police n'est pas installée ({@code system-ui}, police de titre
     * auto-hébergée). Polices installées avec Windows/Office ; feuille dans un commentaire conditionnel {@code mso},
     * invisible des autres clients.
     */
    public static final String OUTLOOK_TEXT_FONT = "'Segoe UI', Arial, sans-serif";
    public static final String OUTLOOK_MONO_FONT = "Consolas, 'Courier New', monospace";
    /** SEULE classe des emails : blocs de code (police fixe) visés par la feuille Outlook. */
    public static final String MONO_CLASS = "learnai-mono";

    private static final Pattern URL = Pattern.compile("https?://[^\\s<>\"]+");
    /** Code de secours recopié seul sur sa ligne (EmailCode) : un mot long sans espace qui n'est pas un lien. */
    private static final Pattern CODE = Pattern.compile("[A-Za-z0-9_.~-]{16,}");

    private static volatile EmailHtml standard;

    private final Map<String, String> tokens;

    public EmailHtml(DesignTokens designTokens) {
        Map<String, String> light = designTokens.theme(THEME);
        for (String name : TOKENS) {
            String value = light.get(name);
            if (value == null || value.isBlank() || value.contains("var(")) {
                throw new IllegalStateException("Design token missing or not resolved for the emails: " + name);
            }
        }
        this.tokens = light;
    }

    /** Rendu avec le fichier de jetons livré (chargé une fois). */
    public static EmailHtml standard() {
        EmailHtml current = standard;
        if (current == null) {
            current = new EmailHtml(DesignTokens.load());
            standard = current;
        }
        return current;
    }

    private String token(String name) {
        return tokens.get(name);
    }

    /**
     * Document HTML complet.
     *
     * @param language  langue du destinataire ({@code fr}|{@code en}) => attribut {@code lang}
     * @param subject   sujet (titre du document)
     * @param body      corps texte de l'email
     * @param tagline   sous-titre de l'en-tête, traduit
     * @param footer    pied de page, traduit
     */
    public String render(String language, String subject, String body, String tagline, String footer) {
        StringBuilder html = new StringBuilder(4096);
        html.append("<!DOCTYPE html>\n<html lang=\"").append(escape(language)).append("\">\n<head>\n")
                .append("<meta charset=\"utf-8\">\n")
                .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
                .append("<meta name=\"color-scheme\" content=\"light only\">\n")
                .append("<meta name=\"supported-color-schemes\" content=\"light\">\n")
                .append("<title>").append(escape(subject)).append("</title>\n")
                .append("<!--[if mso]>\n<style>\nbody, table, td, p, a { font-family: ").append(OUTLOOK_TEXT_FONT)
                .append(" !important; }\n.").append(MONO_CLASS).append(" { font-family: ").append(OUTLOOK_MONO_FONT)
                .append(" !important; }\n</style>\n<![endif]-->\n</head>\n");
        html.append("<body style=\"").append(style("margin:0", "padding:0",
                "background-color:" + token("color-background"), "color:" + token("color-text"),
                "font-family:" + token("font-family-base"), "font-size:16px", "line-height:1.5")).append("\">\n");
        html.append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"")
                .append(style("width:100%", "background-color:" + token("color-background"),
                        "color:" + token("color-text")))
                .append("\" bgcolor=\"").append(token("color-background")).append("\">\n<tr><td align=\"center\" style=\"")
                .append(style("padding:24px 12px", "color:" + token("color-text"))).append("\">\n");
        // Story #159 : table fantôme à largeur fixe pour Outlook pour Windows (max-width ignoré : pleine largeur sinon)
        html.append("<!--[if mso]>\n<table role=\"presentation\" width=\"").append(CONTENT_WIDTH)
                .append("\" align=\"center\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\"><tr><td>\n<![endif]-->\n");
        html.append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\" style=\"")
                .append(style("width:100%", "max-width:600px", "border-collapse:separate",
                        "background-color:" + token("color-surface"), "color:" + token("color-text"),
                        "border:1px solid " + token("color-border"), "border-radius:" + token("radius-lg")))
                .append("\" bgcolor=\"").append(token("color-surface")).append("\">\n");
        // En-tête v2 : dégradé de l'en-tête (couleur pleine de départ pour les clients sans dégradé)
        html.append("<tr><td data-email=\"header\" bgcolor=\"").append(token("gradient-header-start")).append("\" style=\"")
                .append(style("padding:24px 28px", "background-color:" + token("gradient-header-start"),
                        "background-image:" + token("gradient-header"), "color:" + token("color-header-text"),
                        "border-radius:" + token("radius-lg") + " " + token("radius-lg") + " 0 0"))
                .append("\">\n<p style=\"").append(style("margin:0", "color:" + token("color-header-text"),
                        "font-family:" + token("font-family-heading"), "font-size:24px", "font-weight:700",
                        "letter-spacing:0.01em")).append("\">").append(escape(BRAND)).append("</p>\n");
        if (tagline != null && !tagline.isBlank()) {
            html.append("<p style=\"").append(style("margin:4px 0 0", "color:" + token("color-header-muted"),
                    "font-size:14px")).append("\">").append(escape(tagline)).append("</p>\n");
        }
        html.append("</td></tr>\n");
        html.append("<tr><td data-email=\"content\" style=\"").append(style("padding:28px",
                "background-color:" + token("color-surface"), "color:" + token("color-text"))).append("\">\n");
        for (String paragraph : paragraphs(body)) {
            html.append(paragraphHtml(paragraph)).append('\n');
        }
        html.append("</td></tr>\n</table>\n");
        html.append("<!--[if mso]>\n</td></tr></table>\n<![endif]-->\n");
        if (footer != null && !footer.isBlank()) {
            html.append("<p data-email=\"footer\" style=\"").append(style("max-width:" + CONTENT_WIDTH + "px", "margin:16px auto 0",
                    "color:" + token("color-text-muted"), "background-color:" + token("color-background"),
                    "font-size:13px", "text-align:center")).append("\">").append(escape(footer)).append("</p>\n");
        }
        html.append("</td></tr>\n</table>\n</body>\n</html>\n");
        return html.toString();
    }

    /** Paragraphes du texte brut (lignes vides = séparation), lignes conservées. */
    static List<String> paragraphs(String body) {
        List<String> out = new ArrayList<>();
        if (body == null) {
            return out;
        }
        for (String block : body.replace("\r\n", "\n").split("\n\\s*\n")) {
            String trimmed = block.strip();
            if (!trimmed.isEmpty()) {
                out.add(trimmed);
            }
        }
        return out;
    }

    private String paragraphHtml(String paragraph) {
        if (URL.matcher(paragraph).matches()) {
            String url = escape(paragraph);
            return "<p style=\"" + style("margin:0 0 16px", "padding:12px 16px",
                    "background-color:" + token("color-primary-soft"), "color:" + token("color-primary-strong"),
                    "border-radius:" + token("radius-md"), "word-break:break-all") + "\"><a href=\"" + url
                    + "\" style=\"" + style("color:" + token("color-primary-strong"), "font-weight:700",
                    "text-decoration:underline") + "\">" + url + "</a></p>";
        }
        if (CODE.matcher(paragraph).matches()) {
            return "<p class=\"" + MONO_CLASS + "\" style=\"" + style("margin:0 0 16px", "padding:12px 16px",
                    "background-color:" + token("color-code-background"), "color:" + token("color-code-text"),
                    "font-family:" + token("font-family-mono"), "font-size:15px",
                    "border-radius:" + token("radius-sm"), "word-break:break-all") + "\">" + escape(paragraph)
                    + "</p>";
        }
        StringBuilder out = new StringBuilder("<p style=\"").append(style("margin:0 0 16px",
                "color:" + token("color-text"))).append("\">");
        String[] lines = paragraph.split("\n");
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                out.append("<br>");
            }
            out.append(linked(lines[i].strip()));
        }
        return out.append("</p>").toString();
    }

    /** Ligne échappée, adresses rendues cliquables (couleur primaire, soulignées : jamais la couleur seule). */
    private String linked(String line) {
        StringBuilder out = new StringBuilder();
        Matcher m = URL.matcher(line);
        int last = 0;
        while (m.find()) {
            out.append(escape(line.substring(last, m.start())));
            String url = escape(m.group());
            out.append("<a href=\"").append(url).append("\" style=\"").append(style("color:" + token("color-primary"),
                    "text-decoration:underline", "word-break:break-all")).append("\">").append(url).append("</a>");
            last = m.end();
        }
        return out.append(escape(line.substring(last))).toString();
    }

    private static String style(String... declarations) {
        return escape(String.join(";", declarations));
    }

    /** Échappement HTML (texte et attributs). */
    static String escape(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(text.length());
        for (char c : text.toCharArray()) {
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }
}
