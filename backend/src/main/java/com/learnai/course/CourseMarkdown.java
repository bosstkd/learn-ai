package com.learnai.course;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Découpe le Markdown d'un cours en sections : chaque titre de niveau 2 ({@code ## Titre}) ouvre une section.
 * Le texte placé avant le premier {@code ##} (titre H1 du fichier, résumé de leçon {@code ### Lesson summary} lu
 * par {@link #lessonSummary}) n'appartient à aucune section.
 * Les lignes situées dans un bloc de code délimité (``` ou ~~~) ne sont jamais prises pour des titres.
 * Chaque section se termine par un encadré {@code ### Key takeaways} : une liste (puces ou numéros) de
 * {@value #MIN_KEY_TAKEAWAYS} à {@value #MAX_KEY_TAKEAWAYS} points, rien d'autre après (story #26). Il est retiré
 * du Markdown de la section et exposé dans {@link CourseSection#keyTakeaways()}.
 */
public final class CourseMarkdown {

    /** Une section doit se lire en 5 minutes au plus : environ 800 mots. */
    public static final int MAX_SECTION_WORDS = 800;

    /** Vitesse de lecture retenue pour un texte technique en anglais. */
    public static final int WORDS_PER_MINUTE = 200;

    /**
     * Temps de pratique d'un exemple de code (le reproduire, l'exécuter, le modifier), estimé d'après sa LONGUEUR :
     * {@link #PRACTICE_BASE_MINUTES} + une minute par tranche de {@link #PRACTICE_LINES_PER_MINUTE} lignes non
     * vides, plafonné à {@link #MAX_ESTIMATED_PRACTICE_MINUTES}, puis multiplié selon la DIFFICULTÉ déclarée dans
     * la ligne d'ouverture du bloc ({@code ```python difficulty=hard} : easy x0.5, normal x1, hard x2, arrondi
     * supérieur) ou, sans annotation, DÉDUITE de la structure du code ({@link #inferDifficulty}). {@code practice=N} (0 à {@link #MAX_DECLARED_PRACTICE_MINUTES}) remplace l'estimation
     * (0 = exemple à lire seulement). Les blocs de texte brut ({@link #NON_PRACTICE_LANGUAGES} : sortie de
     * console, schéma...) ne comptent pas.
     */
    public static final int PRACTICE_BASE_MINUTES = 1;

    /** Lignes de code (non vides) pratiquées par minute au-delà de la base. */
    public static final int PRACTICE_LINES_PER_MINUTE = 5;

    /** Plafond de l'estimation automatique d'un bloc (avant difficulté) : au-delà, déclarer {@code practice=N}. */
    public static final int MAX_ESTIMATED_PRACTICE_MINUTES = 15;

    /** Valeur maximale acceptée pour {@code practice=N}. */
    public static final int MAX_DECLARED_PRACTICE_MINUTES = 120;

    /** Coefficients (en pourcentage) des difficultés déclarables par {@code difficulty=...}. */
    static final java.util.Map<String, Integer> DIFFICULTY_PERCENT = java.util.Map.of("easy", 50, "normal", 100,
            "hard", 200);

    /** Langages de bloc qui ne sont pas des exemples à pratiquer. */
    static final java.util.Set<String> NON_PRACTICE_LANGUAGES = java.util.Set.of("", "text", "txt", "plaintext", "output");

    /** Titre de l'encadré qui termine chaque section (story #26). */
    public static final String KEY_TAKEAWAYS_HEADING = "Key takeaways";

    /** Nombre de points clés exigé à la fin de chaque section. */
    public static final int MIN_KEY_TAKEAWAYS = 3;
    public static final int MAX_KEY_TAKEAWAYS = 5;

    /**
     * Story #41 : titre du RÉSUMÉ DE LEÇON, placé dans le préambule du fichier (après le titre {@code # ...}, avant
     * la première section {@code ## }) : liste de {@value #MIN_SUMMARY_POINTS} à {@value #MAX_SUMMARY_POINTS}
     * points essentiels du cours entier, affichée en fin de cours avant l'examen et dans la fiche du module.
     */
    public static final String LESSON_SUMMARY_HEADING = "Lesson summary";

    /** Nombre de points exigé dans le résumé de leçon (story #41). */
    public static final int MIN_SUMMARY_POINTS = 3;
    public static final int MAX_SUMMARY_POINTS = 5;

    private static final Pattern TAKEAWAYS_HEADING = Pattern.compile("^###\\s+Key takeaways\\s*#*\\s*$");
    private static final Pattern SUMMARY_HEADING = Pattern.compile("^###\\s+Lesson summary\\s*#*\\s*$");
    private static final Pattern LIST_ITEM = Pattern.compile("^(?:[-*+]|\\d{1,2}[.)])\\s+(.*)$");
    private static final Pattern FENCE_INFO = Pattern.compile("^\\s{0,3}(`{3,}|~{3,})\\s*([^\\s`{]*)(.*)$");
    private static final Pattern ATTRIBUTE = Pattern.compile("(?:^|\\s)(practice|difficulty)=(\\S*)");
    private static final Pattern SECTION_HEADING = Pattern.compile("^##\\s+(.+?)\\s*#*\\s*$");
    private static final Pattern FENCE = Pattern.compile("^\\s{0,3}(`{3,}|~{3,})");
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]");

    private CourseMarkdown() {
    }

    /**
     * @throws IllegalArgumentException aucune section, section vide, section de plus de {@link #MAX_SECTION_WORDS} mots
     *                                  ou section qui ne se termine pas par ses points clés (voir {@link #keyTakeaways})
     */
    public static List<CourseSection> split(String courseId, String markdown) {
        List<CourseSection> sections = new ArrayList<>();
        String title = null;
        StringBuilder body = new StringBuilder();
        String fence = null;
        for (String line : markdown.replace("\r\n", "\n").split("\n", -1)) {
            Matcher fenceMatcher = FENCE.matcher(line);
            if (fenceMatcher.find()) {
                String marker = fenceMatcher.group(1);
                if (fence == null) {
                    fence = marker;
                } else if (marker.charAt(0) == fence.charAt(0) && marker.length() >= fence.length()) {
                    fence = null;
                }
            }
            Matcher heading = SECTION_HEADING.matcher(line);
            if (fence == null && heading.matches()) {
                if (title != null) {
                    sections.add(section(courseId, sections.size() + 1, title, body.toString()));
                }
                title = heading.group(1);
                body.setLength(0);
            } else if (title != null) {
                body.append(line).append('\n');
            }
        }
        if (title != null) {
            sections.add(section(courseId, sections.size() + 1, title, body.toString()));
        }
        if (sections.isEmpty()) {
            throw new IllegalArgumentException("Course '" + courseId + "' has no '## ' section.");
        }
        return List.copyOf(sections);
    }

    /**
     * Résumé de leçon (story #41) : points de la liste qui suit {@code ### Lesson summary} dans le PRÉAMBULE du
     * Markdown (avant la première section {@code ## }, hors blocs de code). Rien d'autre qu'une liste ne peut suivre
     * ce titre dans le préambule ; un point peut continuer sur les lignes indentées suivantes ; points distincts.
     *
     * @throws IllegalArgumentException résumé absent, placé dans une section, suivi d'autre chose qu'une liste,
     *                                  points en double ou nombre de points hors
     *                                  [{@value #MIN_SUMMARY_POINTS}, {@value #MAX_SUMMARY_POINTS}]
     */
    public static List<String> lessonSummary(String courseId, String markdown) {
        String where = "Course '" + courseId + "'";
        List<String> preamble = new ArrayList<>();
        boolean inSections = false;
        int heading = -1;
        String fence = null;
        for (String line : markdown.replace("\r\n", "\n").split("\n", -1)) {
            Matcher fenceMatcher = FENCE.matcher(line);
            boolean fenceLine = fenceMatcher.find();
            if (fenceLine) {
                String marker = fenceMatcher.group(1);
                if (fence == null) {
                    fence = marker;
                } else if (marker.charAt(0) == fence.charAt(0) && marker.length() >= fence.length()) {
                    fence = null;
                }
            }
            boolean code = fenceLine || fence != null;
            if (!code && SECTION_HEADING.matcher(line).matches()) {
                inSections = true;
            } else if (!code && SUMMARY_HEADING.matcher(line).matches()) {
                if (inSections) {
                    throw new IllegalArgumentException(where + ": '### " + LESSON_SUMMARY_HEADING
                            + "' must be placed before the first '## ' section.");
                }
                if (heading >= 0) {
                    throw new IllegalArgumentException(where + " has two '### " + LESSON_SUMMARY_HEADING + "' lists.");
                }
                heading = preamble.size();
            }
            if (!inSections) {
                preamble.add(line);
            }
        }
        if (heading < 0) {
            throw new IllegalArgumentException(where + " must start with a '### " + LESSON_SUMMARY_HEADING
                    + "' list of " + MIN_SUMMARY_POINTS + " to " + MAX_SUMMARY_POINTS
                    + " points (after its title, before its first '## ' section).");
        }
        List<String> points = listItems(where + ": only a list may follow '### " + LESSON_SUMMARY_HEADING + "'",
                preamble.subList(heading + 1, preamble.size()));
        if (points.size() < MIN_SUMMARY_POINTS || points.size() > MAX_SUMMARY_POINTS) {
            throw new IllegalArgumentException(where + " has " + points.size() + " lesson summary points (expected "
                    + MIN_SUMMARY_POINTS + " to " + MAX_SUMMARY_POINTS + ").");
        }
        if (points.stream().map(p -> p.toLowerCase(java.util.Locale.ROOT)).distinct().count() < points.size()) {
            throw new IllegalArgumentException(where + " repeats a lesson summary point.");
        }
        return List.copyOf(points);
    }

    /** Éléments d'une liste (puces ou numéros ; ligne indentée = suite du point) ; autre chose => erreur. */
    private static List<String> listItems(String error, List<String> lines) {
        List<String> points = new ArrayList<>();
        for (String line : lines) {
            Matcher item = LIST_ITEM.matcher(line);
            if (line.isBlank()) {
                continue;
            }
            if (item.matches() && !item.group(1).isBlank()) {
                points.add(item.group(1).strip());
            } else if (!points.isEmpty() && Character.isWhitespace(line.charAt(0))) {
                int last = points.size() - 1;
                points.set(last, points.get(last) + " " + line.strip());
            } else {
                throw new IllegalArgumentException(error + " (found '" + line.strip() + "').");
            }
        }
        return points;
    }

    /** Nombre de mots : jetons séparés par des blancs contenant au moins une lettre ou un chiffre (code compris). */
    public static int countWords(String text) {
        int count = 0;
        for (String token : text.trim().split("\\s+")) {
            if (WORD.matcher(token).find()) {
                count++;
            }
        }
        return count;
    }

    /**
     * Temps de lecture d'un cours = somme des temps de lecture de ses sections (0 sans contenu). C'est la part
     * « lecture » de la durée affichée dans la roadmap et sur la page du cours.
     */
    public static int totalMinutes(List<CourseSection> sections) {
        return sections.stream().mapToInt(CourseSection::readingMinutes).sum();
    }

    /**
     * Temps de pratique d'un cours = somme des temps de pratique de ses exemples de code (blocs délimités dont le
     * langage n'est pas du texte brut, voir {@link #PRACTICE_BASE_MINUTES}), toutes sections confondues.
     *
     * @throws IllegalArgumentException annotation {@code practice=}/{@code difficulty=} invalide
     */
    public static int practiceMinutes(List<CourseSection> sections) {
        return sections.stream().mapToInt(s -> codeExamples(s.markdown()).stream()
                .mapToInt(CodeExample::practiceMinutes).sum()).sum();
    }

    /**
     * Exemple de code à pratiquer : langage, nombre de lignes non vides, annotations de la ligne d'ouverture
     * ({@code declaredMinutes} = {@code practice=N} ou {@code null} ; {@code difficulty} = easy|normal|hard).
     */
    record CodeExample(String language, int lines, Integer declaredMinutes, String difficulty,
                       boolean difficultyDeclared, List<String> code, List<String> reasons) {

        CodeExample {
            code = code == null ? List.of() : List.copyOf(code);
            reasons = reasons == null ? List.of() : List.copyOf(reasons);
        }

        CodeExample(String language, int lines, Integer declaredMinutes, String difficulty,
                    boolean difficultyDeclared) {
            this(language, lines, declaredMinutes, difficulty, difficultyDeclared, List.of(), List.of());
        }

        CodeExample(String language, int lines, Integer declaredMinutes, String difficulty) {
            this(language, lines, declaredMinutes, difficulty, true);
        }

        /** Estimation (voir {@link CourseMarkdown#PRACTICE_BASE_MINUTES}). */
        int practiceMinutes() {
            if (declaredMinutes != null) {
                return declaredMinutes;
            }
            int byLength = Math.min(MAX_ESTIMATED_PRACTICE_MINUTES,
                    PRACTICE_BASE_MINUTES + (lines + PRACTICE_LINES_PER_MINUTE - 1) / PRACTICE_LINES_PER_MINUTE);
            return Math.max(1, (byLength * DIFFICULTY_PERCENT.get(difficulty) + 99) / 100);
        }
    }

    /** Blocs de code délimités à pratiquer dans un texte Markdown (hors texte brut), dans l'ordre. */
    static List<CodeExample> codeExamples(String markdown) {
        List<CodeExample> examples = new ArrayList<>();
        String fence = null;
        String language = null;
        String attributes = null;
        List<String> code = new ArrayList<>();
        for (String line : markdown.replace("\r\n", "\n").split("\n", -1)) {
            Matcher m = FENCE_INFO.matcher(line);
            if (fence != null && m.find() && m.group(2).isEmpty() && m.group(3).isBlank()
                    && m.group(1).charAt(0) == fence.charAt(0) && m.group(1).length() >= fence.length()) {
                if (!NON_PRACTICE_LANGUAGES.contains(language)) {
                    examples.add(example(language, code, attributes));
                }
                fence = null;
            } else if (fence != null) {
                if (!line.isBlank()) {
                    code.add(line);
                }
            } else if (m.reset().find()) {
                fence = m.group(1);
                language = m.group(2).toLowerCase(java.util.Locale.ROOT);
                attributes = m.group(3);
                code = new ArrayList<>();
            }
        }
        return examples;
    }

    /** Débuts de ligne d'une structure de contrôle (Python, shell, langages à accolades). */
    private static final Pattern CONTROL_FLOW = Pattern.compile(
            "^\\s*(?:\\}\\s*)?(?:if|elif|else|for|while|try|except|finally|with|match|case|catch|switch|do|then|fi|done)\\b");
    /** Définitions de fonction ou de classe. */
    private static final Pattern DEFINITION = Pattern.compile(
            "^\\s*(?:async\\s+)?(?:def|class|function|fn|func)\\s|\\blambda\\b|=>");
    /** Constructions avancées : décorateur, générateur, asynchrone, compréhension. */
    private static final Pattern ADVANCED = Pattern.compile(
            "^\\s*@\\w|\\byield\\b|\\bawait\\b|\\basync\\b|[\\[({][^\\])}]*\\bfor\\b[^\\])}]*\\bin\\b");

    /**
     * Familles de NOTIONS difficiles même en une ligne (story #97) : algèbre linéaire (produit matriciel {@code @},
     * {@code einsum}, transposée, diffusion {@code [:, None]}/{@code newaxis}), différentiation automatique
     * ({@code backward}, {@code no_grad}, {@code requires_grad}, {@code autograd}, {@code grad(}), probabilités
     * numériquement délicates ({@code softmax}, {@code logsumexp}, {@code log_softmax}, {@code cross_entropy}) et
     * programmation fonctionnelle ({@code reduce}, {@code functools}, {@code partial}).
     */
    static final java.util.Map<String, Pattern> CONCEPTS = java.util.Map.of(
            "linear-algebra", Pattern.compile(
                    "\\S\\s@\\s*[\\w(\\[]|\\beinsum\\b|\\.T\\b|\\bnewaxis\\b|\\[\\s*:\\s*,\\s*None\\s*\\]"),
            "autodiff", Pattern.compile(
                    "\\.backward\\(|\\bno_grad\\b|\\brequires_grad\\b|\\bautograd\\b|\\bjax\\.grad\\b"),
            "probability", Pattern.compile("\\b(?:log_)?softmax\\b|\\blogsumexp\\b|\\bcross_entropy\\b"),
            "functional", Pattern.compile("\\breduce\\(|\\bfunctools\\b|\\bpartial\\("));
    private static final Pattern DEF_NAME = Pattern.compile("^\\s*(?:async\\s+)?def\\s+(\\w+)\\s*\\(");

    /**
     * Difficulté d'un exemple sans annotation, déduite de sa STRUCTURE et de ses NOTIONS (pure) : un point par
     * critère présent (structure de contrôle ; définition de fonction/classe ; imbrication d'au moins 2 niveaux ;
     * construction avancée : décorateur, générateur, async, compréhension ; au moins 6 structures/définitions) + un
     * point pour UNE famille de notions de {@link #CONCEPTS} ou récursion (fonction qui s'appelle elle-même), 3
     * points (hard d'emblée) pour deux familles ou plus.
     * Code linéaire sans notion (0 point : appels, affectations) => easy ; 1-2 points => normal ; 3 et plus =>
     * hard. Un exemple court mais conceptuellement difficile ({@code softmax(q @ k.T)}) n'est donc plus « easy ».
     * Les commentaires ({@code #}, {@code //}) sont ignorés. L'annotation {@code difficulty=} reste prioritaire.
     */
    static String inferDifficulty(List<String> codeLines) {
        return estimateDifficulty(codeLines).difficulty();
    }

    /**
     * Difficulté déduite et ses RAISONS (story #105), lisibles par l'expert (fiche de relecture) : chaque critère
     * qui a rapporté des points, dans l'ordre {@code control-flow}, {@code definition}, {@code nesting},
     * {@code advanced-construct}, {@code many-structures}, puis {@code concept:<famille>} (familles triées,
     * {@code concept:recursion} compris). Aucune raison = easy.
     */
    public record DifficultyEstimate(String difficulty, int score, List<String> reasons) {

        public DifficultyEstimate {
            reasons = List.copyOf(reasons);
        }
    }

    /** Voir {@link #inferDifficulty} : même calcul, avec les critères retenus. */
    static DifficultyEstimate estimateDifficulty(List<String> codeLines) {
        int control = 0;
        int definitions = 0;
        int maxDepth = 0;
        boolean advanced = false;
        java.util.Set<String> concepts = new java.util.HashSet<>();
        String currentDef = null;
        int defIndent = 0;
        for (String raw : codeLines) {
            String line = raw.replace("\t", "    ");
            String trimmed = line.strip();
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("//")) {
                continue;
            }
            int indent = line.length() - line.stripLeading().length();
            maxDepth = Math.max(maxDepth, indent / 4);
            if (CONTROL_FLOW.matcher(line).find()) {
                control++;
            }
            if (DEFINITION.matcher(line).find()) {
                definitions++;
            }
            if (ADVANCED.matcher(line).find()) {
                advanced = true;
            }
            CONCEPTS.forEach((family, pattern) -> {
                if (pattern.matcher(line).find()) {
                    concepts.add(family);
                }
            });
            Matcher def = DEF_NAME.matcher(line);
            if (def.find()) {
                currentDef = def.group(1);
                defIndent = indent;
            } else if (currentDef != null && indent <= defIndent) {
                currentDef = null;
            } else if (currentDef != null
                    && Pattern.compile("\\b" + Pattern.quote(currentDef) + "\\(").matcher(line).find()) {
                concepts.add("recursion");
            }
        }
        int score = (control > 0 ? 1 : 0) + (definitions > 0 ? 1 : 0) + (maxDepth >= 2 ? 1 : 0)
                + (advanced ? 1 : 0) + (control + definitions >= 6 ? 1 : 0) + (concepts.size() >= 2 ? 3 : concepts.size());
        List<String> reasons = new ArrayList<>();
        if (control > 0) {
            reasons.add("control-flow");
        }
        if (definitions > 0) {
            reasons.add("definition");
        }
        if (maxDepth >= 2) {
            reasons.add("nesting");
        }
        if (advanced) {
            reasons.add("advanced-construct");
        }
        if (control + definitions >= 6) {
            reasons.add("many-structures");
        }
        concepts.stream().sorted().forEach(family -> reasons.add("concept:" + family));
        return new DifficultyEstimate(score == 0 ? "easy" : score >= 3 ? "hard" : "normal", score, reasons);
    }

    private static CodeExample example(String language, List<String> code, String attributes) {
        int lines = code.size();
        Integer declared = null;
        String difficulty = null;
        Matcher a = ATTRIBUTE.matcher(attributes);
        while (a.find()) {
            String value = a.group(2);
            if (a.group(1).equals("practice")) {
                if (!value.matches("\\d{1,3}") || Integer.parseInt(value) > MAX_DECLARED_PRACTICE_MINUTES) {
                    throw new IllegalArgumentException("Invalid practice=" + value + " on a '" + language
                            + "' code block (0 to " + MAX_DECLARED_PRACTICE_MINUTES + " minutes).");
                }
                declared = Integer.parseInt(value);
            } else {
                if (!DIFFICULTY_PERCENT.containsKey(value)) {
                    throw new IllegalArgumentException("Invalid difficulty=" + value + " on a '" + language
                            + "' code block (easy, normal or hard).");
                }
                difficulty = value;
            }
        }
        DifficultyEstimate estimate = estimateDifficulty(code);
        return difficulty == null
                ? new CodeExample(language, lines, declared, estimate.difficulty(), false, code, estimate.reasons())
                : new CodeExample(language, lines, declared, difficulty, true, code, estimate.reasons());
    }

    public static int readingMinutes(int words) {
        return Math.max(1, (words + WORDS_PER_MINUTE - 1) / WORDS_PER_MINUTE);
    }

    private static CourseSection section(String courseId, int order, String title, String rawBody) {
        String body = rawBody.strip();
        if (body.isEmpty()) {
            throw new IllegalArgumentException("Section '" + title + "' of course '" + courseId + "' is empty.");
        }
        int words = countWords(title) + countWords(body);
        if (words > MAX_SECTION_WORDS) {
            throw new IllegalArgumentException("Section '" + title + "' of course '" + courseId + "' has " + words
                    + " words (max " + MAX_SECTION_WORDS + ").");
        }
        Takeaways takeaways = keyTakeaways(courseId, title, body);
        if (takeaways.markdown().isEmpty()) {
            throw new IllegalArgumentException("Section '" + title + "' of course '" + courseId
                    + "' has key takeaways but no content.");
        }
        return new CourseSection(order, title, takeaways.markdown() + "\n", words, readingMinutes(words),
                takeaways.points());
    }

    /** Contenu d'une section sans son encadré final, et les points clés de cet encadré. */
    record Takeaways(String markdown, List<String> points) {
    }

    /**
     * Sépare l'encadré {@code ### Key takeaways} qui termine une section (titre hors bloc de code, puis
     * uniquement des éléments de liste ; un élément peut continuer sur les lignes indentées suivantes).
     *
     * @throws IllegalArgumentException encadré absent, suivi d'autre chose qu'une liste, ou nombre de points hors
     *                                  [{@value #MIN_KEY_TAKEAWAYS}, {@value #MAX_KEY_TAKEAWAYS}]
     */
    static Takeaways keyTakeaways(String courseId, String title, String body) {
        String where = "Section '" + title + "' of course '" + courseId + "'";
        List<String> lines = List.of(body.split("\n", -1));
        int heading = -1;
        String fence = null;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            Matcher fenceMatcher = FENCE.matcher(line);
            if (fenceMatcher.find()) {
                String marker = fenceMatcher.group(1);
                if (fence == null) {
                    fence = marker;
                } else if (marker.charAt(0) == fence.charAt(0) && marker.length() >= fence.length()) {
                    fence = null;
                }
            } else if (fence == null && TAKEAWAYS_HEADING.matcher(line).matches()) {
                heading = i;
            }
        }
        if (heading < 0) {
            throw new IllegalArgumentException(where + " must end with a '### " + KEY_TAKEAWAYS_HEADING
                    + "' list of " + MIN_KEY_TAKEAWAYS + " to " + MAX_KEY_TAKEAWAYS + " points.");
        }
        List<String> points = listItems(where + ": only a list may follow '### " + KEY_TAKEAWAYS_HEADING + "'",
                lines.subList(heading + 1, lines.size()));
        if (points.size() < MIN_KEY_TAKEAWAYS || points.size() > MAX_KEY_TAKEAWAYS) {
            throw new IllegalArgumentException(where + " has " + points.size() + " key takeaways (expected "
                    + MIN_KEY_TAKEAWAYS + " to " + MAX_KEY_TAKEAWAYS + ").");
        }
        return new Takeaways(String.join("\n", lines.subList(0, heading)).strip(), List.copyOf(points));
    }
}
