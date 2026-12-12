package com.learnai.mail;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Story #159 : SIMULATION APPROCHÉE des principaux clients de messagerie, d'après les tableaux de prise en charge
 * publics (caniemail.com) : ce qu'un client retire du HTML d'un email avant de l'afficher. Ne remplace pas un essai
 * dans les vrais clients (procédure manuelle : docs/06-recette-de-livraison.md, aperçus écrits par
 * {@code EmailPreviewsTest}) mais garantit les replis attendus : dégradé de l'en-tête => couleur pleine, largeur fixe
 * et polices installées sous Outlook pour Windows, liens soulignés partout.
 */
final class EmailClients {

    /**
     * Un client : déplie-t-il les commentaires conditionnels {@code [if mso]} (seul Outlook pour Windows), affiche-t-il
     * les dégradés CSS, quelles propriétés inline ignore-t-il.
     */
    record Client(String name, boolean outlookConditionals, boolean gradients, Set<String> unsupported) {
    }

    /** Outlook 2016-2021 / 365 pour Windows (moteur de rendu Word). */
    static final Client OUTLOOK_WINDOWS = new Client("Outlook for Windows (Word engine)", true, false,
            Set.of("background-image", "border-radius", "max-width", "word-break"));
    /** Gmail (web, Android, iOS) : styles inline pris en charge, dégradés compris ; commentaires retirés. */
    static final Client GMAIL = new Client("Gmail (web, Android, iOS)", false, true, Set.of());
    /** Clients sans dégradé CSS (Yahoo Mail, anciens Outlook.com, client Android natif). */
    static final Client NO_GRADIENT = new Client("Clients without CSS gradients (Yahoo Mail, older Outlook.com, Android Mail)",
            false, false, Set.of());
    /** Apple Mail (macOS, iOS) : moteur WebKit, tout est pris en charge. */
    static final Client APPLE_MAIL = new Client("Apple Mail (macOS, iOS)", false, true, Set.of());

    static final List<Client> ALL = List.of(OUTLOOK_WINDOWS, GMAIL, NO_GRADIENT, APPLE_MAIL);

    /**
     * Propriétés inline dont la prise en charge a été ÉVALUÉE pour ces clients : toute nouvelle propriété employée par
     * {@link EmailHtml} doit être évaluée (caniemail.com) puis ajoutée ici, ou à {@code unsupported} d'un client.
     */
    static final Set<String> EVALUATED_PROPERTIES = Set.of("margin", "padding", "background-color", "background-image",
            "color", "font-family", "font-size", "font-weight", "line-height", "letter-spacing", "width", "max-width",
            "border", "border-collapse", "border-radius", "text-align", "text-decoration", "word-break");

    /** Polices installées avec Windows/Office (Outlook ne parcourt pas la pile : 1re police seule, sinon Times). */
    static final Set<String> WINDOWS_FONTS = Set.of("Segoe UI", "Arial", "Calibri", "Tahoma", "Verdana", "Consolas",
            "Courier New");

    private static final Pattern MSO_BLOCK = Pattern.compile("<!--\\[if mso\\]>(.*?)<!\\[endif\\]-->", Pattern.DOTALL);
    private static final Pattern COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
    private static final Pattern STYLE_ATTRIBUTE = Pattern.compile("style=\"([^\"]*)\"");
    private static final Pattern STYLE_SHEET = Pattern.compile("<style>(.*?)</style>", Pattern.DOTALL);
    private static final Pattern FONT_RULE = Pattern.compile("([^{}]+)\\{\\s*font-family:\\s*([^;!]+?)\\s*!important;\\s*\\}");
    private static final Pattern TAG = Pattern.compile("<(/?)([a-zA-Z0-9]+)([^>]*)>|([^<]+)");
    private static final Pattern CLASS = Pattern.compile("class=\"([^\"]*)\"");
    private static final Set<String> VOID = Set.of("meta", "br", "img", "hr", "input", "link");

    private EmailClients() {
    }

    /** Vue d'un client autre qu'Outlook : commentaires (conditionnels compris) retirés. */
    static String withoutConditionalComments(String html) {
        return COMMENT.matcher(MSO_BLOCK.matcher(html).replaceAll("")).replaceAll("");
    }

    /** HTML tel que le client l'affiche : conditionnels dépliés ou retirés, propriétés non prises en charge retirées. */
    static String render(Client client, String html) {
        String unfolded = client.outlookConditionals()
                ? MSO_BLOCK.matcher(html).replaceAll(m -> Matcher.quoteReplacement(m.group(1)))
                : MSO_BLOCK.matcher(html).replaceAll("");
        unfolded = COMMENT.matcher(unfolded).replaceAll("");
        Matcher m = STYLE_ATTRIBUTE.matcher(unfolded);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            List<String> kept = new ArrayList<>();
            for (String declaration : m.group(1).split(";")) {
                String property = property(declaration);
                if (property == null) {
                    continue;
                }
                boolean gradient = property.equals("background-image") && declaration.contains("gradient(");
                if (!client.unsupported().contains(property) && !(gradient && !client.gradients())) {
                    kept.add(declaration);
                }
            }
            m.appendReplacement(out, Matcher.quoteReplacement("style=\"" + String.join(";", kept) + "\""));
        }
        m.appendTail(out);
        return out.toString();
    }

    /** Propriétés CSS employées dans les attributs style. */
    static Set<String> properties(String html) {
        Set<String> out = new java.util.TreeSet<>();
        Matcher m = STYLE_ATTRIBUTE.matcher(html);
        while (m.find()) {
            for (String declaration : m.group(1).split(";")) {
                String property = property(declaration);
                if (property != null) {
                    out.add(property);
                }
            }
        }
        return out;
    }

    /** Déclaration inline d'une propriété du 1er élément porteur de {@code marker} (ex. data-email="header"). */
    static Map<String, String> stylesOf(String html, String marker) {
        int at = html.indexOf(marker);
        if (at < 0) {
            return Map.of();
        }
        int start = html.lastIndexOf('<', at);
        int end = html.indexOf('>', at);
        return declarations(html.substring(start, end + 1));
    }

    record FontRun(String text, String firstFont, boolean code) {
    }

    /**
     * Texte du corps et 1re police RÉELLEMENT employée : règles {@code !important} des feuilles (sélecteurs simples
     * élément ou .classe) prioritaires sur le style inline, sinon héritage ; « code » = dans un bloc à police fixe.
     */
    static List<FontRun> fonts(String rendered) {
        Map<String, String> rules = new LinkedHashMap<>();
        Matcher sheet = STYLE_SHEET.matcher(rendered);
        while (sheet.find()) {
            Matcher rule = FONT_RULE.matcher(sheet.group(1));
            while (rule.find()) {
                for (String selector : rule.group(1).split(",")) {
                    rules.put(selector.strip(), rule.group(2).strip());
                }
            }
        }
        List<FontRun> runs = new ArrayList<>();
        Deque<Element> stack = new ArrayDeque<>();
        boolean inBody = false;
        Matcher m = TAG.matcher(rendered.substring(rendered.indexOf("<html")));
        while (m.find()) {
            if (m.group(4) != null) {
                String text = m.group(4).strip();
                if (inBody && !text.isEmpty()) {
                    String font = null;
                    boolean code = false;
                    for (Element element : stack) {
                        code |= element.classes().contains(EmailHtml.MONO_CLASS);
                        if (font == null) {
                            font = element.font(rules);
                        }
                    }
                    runs.add(new FontRun(text, firstFamily(font), code));
                }
                continue;
            }
            String name = m.group(2).toLowerCase(Locale.ROOT);
            if (name.equals("body")) {
                inBody = m.group(1).isEmpty();
            }
            if (!m.group(1).isEmpty()) {
                stack.pop();
            } else if (!VOID.contains(name) && !m.group(3).endsWith("/")) {
                Matcher c = CLASS.matcher(m.group(3));
                Set<String> classes = c.find() ? Set.of(c.group(1).split("\\s+")) : Set.of();
                stack.push(new Element(name, classes, declarations(m.group(3))));
            }
        }
        return runs;
    }

    private record Element(String tag, Set<String> classes, Map<String, String> style) {
        String font(Map<String, String> rules) {
            for (String c : classes) {
                if (rules.containsKey("." + c)) {
                    return rules.get("." + c);
                }
            }
            if (rules.containsKey(tag)) {
                return rules.get(tag);
            }
            return style.get("font-family");
        }
    }

    /** 1re famille d'une pile de polices, sans guillemets ({@code null} si aucune). */
    static String firstFamily(String stack) {
        if (stack == null) {
            return null;
        }
        return stack.split(",")[0].strip().replace("'", "").replace("\"", "").replace("&quot;", "");
    }

    /** Toutes les familles d'une pile. */
    static List<String> families(String stack) {
        return Arrays.stream(stack.split(",")).map(f -> f.strip().replace("'", "")).toList();
    }

    private static Map<String, String> declarations(String tag) {
        Map<String, String> out = new HashMap<>();
        Matcher s = STYLE_ATTRIBUTE.matcher(tag);
        if (s.find()) {
            for (String declaration : s.group(1).split(";")) {
                String property = property(declaration);
                if (property != null) {
                    out.put(property, declaration.substring(declaration.indexOf(':') + 1).strip());
                }
            }
        }
        return out;
    }

    private static String property(String declaration) {
        int colon = declaration.indexOf(':');
        return colon > 0 ? declaration.substring(0, colon).strip().toLowerCase(Locale.ROOT) : null;
    }
}
