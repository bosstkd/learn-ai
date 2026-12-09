package com.learnai.i18n;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Story #129 (pur) : règle des TERMES TECHNIQUES d'une leçon française. Chaque terme du glossaire
 * ({@code i18n/glossary-fr.txt}) est suivi du terme anglais entre parenthèses à sa PREMIÈRE occurrence dans le corps
 * de la leçon, « réseau de neurones (neural network) », et à elle seule. Corps = sections {@code ## } (le résumé de
 * leçon du préambule est un récapitulatif), hors titres, blocs de code et code en ligne ; espaces normalisés (une
 * parenthèse peut passer à la ligne). Correspondance insensible à la casse, pluriel régulier (s/x) accepté.
 *
 * <p>Story #139 : le glossaire n'est plus la seule source. {@link #lessonIssues} y ajoute automatiquement les termes
 * ANNOTÉS par le traducteur dans la leçon ({@code **terme français (english term)**}, le terme anglais figurant dans
 * la leçon anglaise : {@link #annotated}) ; la règle s'applique alors à ces termes DANS CETTE LEÇON (un mot courant
 * comme « pas » (stride) ne s'impose pas aux autres leçons). Le glossaire garde les termes communs à toutes les
 * leçons ; une ligne {@code !forme française = forme anglaise} exclut une annotation de la récolte. Une occurrence
 * comprise dans l'occurrence d'un terme plus long (« composantes principales » dans « analyse en composantes
 * principales ») ne compte pas.
 */
public final class TechnicalTerms {

    /** Terme : formes françaises, formes anglaises acceptées entre parenthèses. */
    public record Term(List<String> french, List<String> english) {
    }

    /**
     * Story #143 : exclusion PROPRE À UNE LEÇON, ligne {@code !<courseId>: français = anglais} : le terme partagé
     * (annoté en gras dans d'autres leçons) n'est pas imposé à la leçon {@code courseId}, qui emploie le terme
     * anglais dans un autre sens. Sans effet sur la récolte ni sur les autres leçons.
     */
    public record LessonExclusion(String courseId, Term term) {

        /** Ligne du glossaire qui la déclare. */
        public String line() {
            return "!" + courseId + ": " + String.join("|", term.french()) + " = " + String.join("|", term.english());
        }

        boolean covers(Term shared) {
            return overlaps(term.english(), shared.english()) && overlaps(term.french(), shared.french());
        }

        private static boolean overlaps(List<String> a, List<String> b) {
            return a.stream().anyMatch(x -> b.stream().anyMatch(y -> y.equalsIgnoreCase(x)));
        }
    }

    /** {@code !<courseId>: …} : identifiant de cours (slug) suivi de deux-points et d'une espace. */
    private static final Pattern LESSON_SCOPE = Pattern.compile("^([a-z0-9]+(?:-[a-z0-9]+)*):\\s+");

    private final List<Term> terms;
    private final List<Term> excluded;
    private final List<LessonExclusion> lessonExclusions;

    private TechnicalTerms(List<Term> terms, List<Term> excluded) {
        this(terms, excluded, List.of());
    }

    private TechnicalTerms(List<Term> terms, List<Term> excluded, List<LessonExclusion> lessonExclusions) {
        this.terms = List.copyOf(terms);
        this.excluded = List.copyOf(excluded);
        this.lessonExclusions = List.copyOf(lessonExclusions);
    }

    /** Lignes {@code !<courseId>: …} (story #143). */
    public List<LessonExclusion> lessonExclusions() {
        return lessonExclusions;
    }

    /** Lignes {@code !…} : annotations à ne pas récolter (story #139). */
    public List<Term> excluded() {
        return excluded;
    }

    public List<Term> terms() {
        return terms;
    }

    /** Glossaire lu depuis son texte (lignes {@code fr|fr = en|en}, {@code #} = commentaire). */
    public static TechnicalTerms parse(String glossary) {
        List<Term> terms = new ArrayList<>();
        List<Term> excluded = new ArrayList<>();
        List<LessonExclusion> lessonExclusions = new ArrayList<>();
        for (String raw : glossary.split("\n")) {
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            boolean exclusion = line.startsWith("!");
            String scope = null;
            if (exclusion) {
                line = line.substring(1).strip();
                Matcher scoped = LESSON_SCOPE.matcher(line);
                if (scoped.find()) {
                    scope = scoped.group(1);
                    line = line.substring(scoped.end());
                }
            }
            int eq = line.indexOf(" = ");
            if (eq < 0) {
                throw new IllegalArgumentException("Glossary line without \" = \": " + line);
            }
            List<String> fr = forms(line.substring(0, eq));
            List<String> en = forms(line.substring(eq + 3));
            if (fr.isEmpty() || en.isEmpty()) {
                throw new IllegalArgumentException("Glossary line without French or English term: " + line);
            }
            Term term = new Term(fr, en);
            if (scope != null) {
                lessonExclusions.add(new LessonExclusion(scope, term));
            } else {
                (exclusion ? excluded : terms).add(term);
            }
        }
        return new TechnicalTerms(terms, excluded, lessonExclusions);
    }

    private static List<String> forms(String part) {
        List<String> forms = new ArrayList<>();
        for (String f : part.split("\\|")) {
            if (!f.isBlank()) {
                forms.add(f.strip());
            }
        }
        return forms;
    }

    /** {@code **terme (english)**} ou (story #141) {@code **terme** (english)} : groupe 1 = français, 2 ou 3 = anglais. */
    private static final Pattern ANNOTATION = Pattern.compile(
            "\\*\\*([^*()]+?)(?:\\s+\\(([a-z][a-z0-9' -]*[a-z0-9])\\)\\*\\*|\\*\\*\\s*\\(([a-z][a-z0-9' -]*[a-z0-9])\\))");
    /** Story #141 : parenthèse qui ressemble à une annotation (anglais en minuscules), en gras ou non. */
    private static final Pattern PARENTHESIS = Pattern.compile(
            "(?<=\\p{L} )\\(([a-z]{2,}(?:[ '-][a-z]{2,})*)\\)");
    private static final Pattern LEADING_ARTICLE = Pattern.compile(
            "^(?:(?:le|la|les|un|une|des|du|de la|de l'|au|aux)\\s+|l'|d')");
    private static final int MAX_TERM_WORDS = 6;
    /** Story #141 : terme annoté en gras dans au moins autant de leçons = terme du domaine, vérifié partout. */
    public static final int MIN_LESSONS_TO_SHARE = 2;
    /** Annotation d'un seul mot plus courte = sigle (« (CT) ») : rappel, pas un terme traduit. */
    private static final int MIN_ENGLISH_LETTERS = 4;

    /**
     * Story #139 (pur) : termes annotés en gras par le traducteur, {@code **terme (english)**}, dont le terme anglais
     * figure (mots entiers, casse ignorée) dans le corps de la leçon anglaise {@code englishMarkdown}. Article initial
     * retiré du terme français ; un terme de plus de {@value #MAX_TERM_WORDS} mots, identique à l'anglais, ou un sigle
     * (un mot anglais de moins de {@value #MIN_ENGLISH_LETTERS} lettres) est ignoré.
     */
    public static List<Term> annotated(String frenchMarkdown, String englishMarkdown) {
        String english = body(englishMarkdown);
        Map<String, Term> found = new LinkedHashMap<>();
        Matcher m = ANNOTATION.matcher(body(frenchMarkdown));
        while (m.find()) {
            String fr = LEADING_ARTICLE.matcher(m.group(1).strip()).replaceFirst("").strip();
            String en = (m.group(2) != null ? m.group(2) : m.group(3)).strip();
            if (fr.isEmpty() || !fr.matches(".*\\p{L}.*") || fr.equals(en) || fr.split("\\s+").length > MAX_TERM_WORDS
                    || isAcronym(en) || !mentions(english, en)) {
                continue;
            }
            found.putIfAbsent(fr, new Term(List.of(fr), List.of(en)));
        }
        return List.copyOf(found.values());
    }

    private static boolean isAcronym(String en) {
        return en.length() < MIN_ENGLISH_LETTERS && !en.contains(" ");
    }

    /** {@code text} (corps normalisé, minuscules) contient le terme anglais {@code en} en mots entiers. */
    private static boolean mentions(String text, String en) {
        return Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(en.toLowerCase(Locale.ROOT))
                + "(?![\\p{L}\\p{N}])").matcher(text).find();
    }

    /** Leçon française et sa leçon anglaise (Markdown complet). */
    public record Lesson(String french, String english) {
    }

    /**
     * Story #141 (pur) : annotations SANS GRAS, {@code terme (english)} (parenthèse précédée d'un mot, mots anglais
     * en minuscules d'au moins 2 lettres : ni formule « (x - h) » ni code), dont le terme anglais figure dans la leçon
     * anglaise mais n'est couvert par aucun terme connu ({@code known} : glossaire, exclusions, termes récoltés) :
     * l'étendue du terme français n'étant pas marquée, la règle ne pourrait pas s'y appliquer. Un sigle est ignoré.
     * Renvoie les termes anglais concernés, dans l'ordre de la leçon, sans doublon.
     */
    public static List<String> unbolded(String frenchMarkdown, String englishMarkdown, TechnicalTerms known) {
        String english = body(englishMarkdown);
        String french = ANNOTATION.matcher(body(frenchMarkdown)).replaceAll(" ");
        Set<String> found = new java.util.LinkedHashSet<>();
        Matcher m = PARENTHESIS.matcher(french);
        while (m.find()) {
            String en = m.group(1).strip();
            if (!isAcronym(en) && mentions(english, en) && !known.knowsEnglish(en)) {
                found.add(en);
            }
        }
        return List.copyOf(found);
    }

    /** Une forme anglaise (pluriel en s toléré) d'un terme ou d'une exclusion vaut {@code en}. */
    boolean knowsEnglish(String en) {
        String e = en.toLowerCase(Locale.ROOT);
        return concat(terms, excluded).stream().flatMap(t -> t.english().stream())
                .map(f -> f.toLowerCase(Locale.ROOT))
                .anyMatch(f -> e.equals(f) || e.equals(f + "s") || f.equals(e + "s"));
    }

    /**
     * Story #141 (pur) : écarts de TOUTES les leçons {@code lessons} (id -> leçon), par id. Chaque leçon est contrôlée
     * pour le glossaire, puis ses propres termes annotés en gras, puis les termes annotés dans les AUTRES leçons dont
     * le terme anglais figure dans SA leçon anglaise (un terme récolté vaut pour toute leçon qui l'emploie ; à
     * terme français différent, l'annotation de la leçon l'emporte) ; enfin toute annotation sans gras d'un terme
     * inconnu est signalée ({@link #unbolded}).
     *
     * <p>Story #143 : l'écart dû à un terme PARTAGÉ nomme les leçons qui l'annotent et l'exclusion à ajouter si la
     * leçon emploie le terme anglais dans un autre sens ; une exclusion de leçon ({@link LessonExclusion}) retire ce
     * terme partagé de CETTE leçon ; une exclusion de leçon qui ne retire rien (leçon inconnue, terme non partagé ou
     * absent de la leçon anglaise) est signalée : à supprimer.
     */
    public Map<String, List<String>> issues(Map<String, Lesson> lessons) {
        Map<String, List<Term>> harvested = new LinkedHashMap<>();
        lessons.forEach((id, l) -> harvested.put(id, annotated(l.french(), l.english())));
        Map<String, Set<String>> annotatedIn = new LinkedHashMap<>();
        harvested.forEach((id, list) -> list.forEach(t ->
                annotatedIn.computeIfAbsent(t.english().get(0), k -> new HashSet<>()).add(id)));
        Set<String> sharedEnglish = new HashSet<>();
        annotatedIn.forEach((en, ids) -> {
            if (ids.size() >= MIN_LESSONS_TO_SHARE) {
                sharedEnglish.add(en);
            }
        });
        Map<String, List<String>> issues = new LinkedHashMap<>();
        Set<LessonExclusion> usedExclusions = new HashSet<>();
        lessons.forEach((id, lesson) -> {
            String english = body(lesson.english());
            List<Term> shared = new ArrayList<>();
            harvested.forEach((other, list) -> {
                if (!other.equals(id)) {
                    list.stream().filter(t -> sharedEnglish.contains(t.english().get(0)))
                            .filter(t -> mentions(english, t.english().get(0)))
                            .filter(t -> {
                                List<LessonExclusion> covering = lessonExclusions.stream()
                                        .filter(x -> x.courseId().equals(id) && x.covers(t)).toList();
                                usedExclusions.addAll(covering);
                                return covering.isEmpty();
                            })
                            .forEach(shared::add);
                }
            });
            TechnicalTerms own = with(harvested.get(id));
            TechnicalTerms all = own.with(shared);
            Set<Term> sharedTerms = new HashSet<>(all.terms);
            sharedTerms.removeAll(own.terms);
            List<String> found = new ArrayList<>(all.issues(id, lesson.french(), term -> !sharedTerms.contains(term)
                    ? "" : " (term annotated in bold in " + String.join(", ",
                            new java.util.TreeSet<>(annotatedIn.get(term.english().get(0)))) + "; if this lesson uses "
                            + "it in another sense, add \"" + new LessonExclusion(id, term).line()
                            + "\" to i18n/glossary-fr.txt)"));
            for (String en : unbolded(lesson.french(), lesson.english(), all)) {
                found.add("course:" + id + ": \"(" + en + ")\" annotates a term that is neither in bold nor in the "
                        + "glossary: write **terme (" + en + ")** (or add it to the glossary)");
            }
            issues.put(id, found);
        });
        for (LessonExclusion x : lessonExclusions) {
            if (!usedExclusions.contains(x)) {
                issues.computeIfAbsent(x.courseId(), k -> new ArrayList<>()).add("course:" + x.courseId()
                        + ": exclusion \"" + x.line() + "\" excludes no shared term of this lesson: remove it");
            }
        }
        return issues;
    }

    /**
     * Glossaire complété par {@code extra} (story #139) : un terme dont une forme française ou anglaise est déjà
     * connue (glossaire ou exclusion) n'est pas ajouté.
     */
    public TechnicalTerms with(List<Term> extra) {
        Set<String> known = new HashSet<>();
        for (Term t : concat(terms, excluded)) {
            t.french().forEach(f -> known.add("fr:" + f.toLowerCase(Locale.ROOT)));
            t.english().forEach(e -> known.add("en:" + e.toLowerCase(Locale.ROOT)));
        }
        List<Term> all = new ArrayList<>(terms);
        for (Term t : extra) {
            boolean clash = t.french().stream().anyMatch(f -> known.contains("fr:" + f.toLowerCase(Locale.ROOT)))
                    || t.english().stream().anyMatch(e -> known.contains("en:" + e.toLowerCase(Locale.ROOT)));
            if (!clash) {
                all.add(t);
                t.french().forEach(f -> known.add("fr:" + f.toLowerCase(Locale.ROOT)));
                t.english().forEach(e -> known.add("en:" + e.toLowerCase(Locale.ROOT)));
            }
        }
        return new TechnicalTerms(all, excluded, lessonExclusions);
    }

    /**
     * Story #139 : écarts d'une leçon française pour le glossaire ET les termes annotés de cette leçon
     * ({@link #annotated} avec sa leçon anglaise {@code englishMarkdown}).
     */
    public List<String> lessonIssues(String courseId, String frenchMarkdown, String englishMarkdown) {
        return with(annotated(frenchMarkdown, englishMarkdown)).issues(courseId, frenchMarkdown);
    }

    private static List<Term> concat(List<Term> a, List<Term> b) {
        List<Term> all = new ArrayList<>(a);
        all.addAll(b);
        return all;
    }

    /** Écarts à la règle dans la leçon {@code markdown} (vide = conforme), chacun préfixé par {@code course:<id>}. */
    public List<String> issues(String courseId, String markdown) {
        return issues(courseId, markdown, term -> "");
    }

    /** {@link #issues(String, String)} avec un complément de message par terme (story #143). */
    private List<String> issues(String courseId, String markdown, java.util.function.Function<Term, String> hint) {
        String body = body(markdown);
        List<String> issues = new ArrayList<>();
        List<int[]> spans = spans(body);
        for (Term term : terms) {
            Matcher m = frenchPattern(term).matcher(body);
            boolean first = true;
            while (m.find()) {
                int start = m.start();
                int end = m.end();
                if (spans.stream().anyMatch(s -> s[0] <= start && end <= s[1] && s[1] - s[0] > end - start)) {
                    continue; // partie d'un terme plus long
                }
                boolean annotated = englishPattern(term).matcher(body.substring(m.end())).lookingAt();
                if (first && !annotated) {
                    issues.add("course:" + courseId + ": first \"" + m.group() + "\" must be followed by ("
                            + term.english().get(0) + ")" + hint.apply(term));
                } else if (!first && annotated) {
                    issues.add("course:" + courseId + ": \"" + m.group() + "\" repeats the English term after its "
                            + "first occurrence" + hint.apply(term));
                }
                first = false;
            }
        }
        return issues;
    }

    /** Occurrences de toutes les formes françaises (pour ignorer un terme inclus dans un terme plus long). */
    private List<int[]> spans(String body) {
        List<int[]> spans = new ArrayList<>();
        for (Term term : terms) {
            Matcher m = frenchPattern(term).matcher(body);
            while (m.find()) {
                spans.add(new int[] {m.start(), m.end()});
            }
        }
        return spans;
    }

    private static Pattern frenchPattern(Term term) {
        return Pattern.compile(term.french().stream()
                        .map(f -> "(?<![\\p{L}\\p{N}-])" + Pattern.quote(f) + "[sx]?(?![\\p{L}\\p{N}])")
                        .reduce((a, b) -> a + "|" + b).orElseThrow(),
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    private static Pattern englishPattern(Term term) {
        return Pattern.compile("(?:\\*\\*)?\\s*\\((?:" + term.english().stream().map(e -> Pattern.quote(e) + "s?")
                        .reduce((a, b) -> a + "|" + b).orElseThrow() + ")\\)",
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    /** Corps de la leçon : sections, sans titres ni code, espaces normalisés (pur). */
    static String body(String markdown) {
        StringBuilder text = new StringBuilder();
        boolean inSections = false;
        String fence = null;
        for (String line : markdown.replace("\r\n", "\n").split("\n", -1)) {
            String trimmed = line.strip();
            if (fence != null) {
                if (trimmed.startsWith(fence) && trimmed.replace(fence.substring(0, 1), "").isEmpty()) {
                    fence = null;
                }
                continue;
            }
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                fence = trimmed.substring(0, 3);
                continue;
            }
            if (line.startsWith("## ")) {
                inSections = true;
                continue;
            }
            if (!inSections || trimmed.startsWith("#")) {
                continue;
            }
            text.append(trimmed.replaceAll("`[^`]*`", " 0 ")).append(' ');
        }
        return text.toString().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }
}
