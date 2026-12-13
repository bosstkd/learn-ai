package com.learnai.glossary;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Story #148 (pur) : EXCLUSIONS DU SURLIGNAGE par leçon. Un mot courant du glossaire employé dans un AUTRE SENS dans
 * une leçon (« classe » = catégorie d'un classifieur, pas la classe d'un programme) ne doit pas y être surligné ni
 * relié à la définition du glossaire. Fichier {@code glossary/highlight-exclusions.txt} : une ligne
 * {@code <courseId> | <fr|en|all> | <terme anglais du glossaire> | <raison>} ; {@code #} = commentaire. Validé au
 * démarrage contre le glossaire LIVRÉ : terme inconnu, langue invalide, raison vide, doublon => démarrage refusé.
 * Une exclusion inutile (terme absent de la leçon) est refusée par {@code HighlightExclusionsTest}.
 */
public final class HighlightExclusions {

    /** Langues d'une exclusion. */
    public enum Scope { FR, EN, ALL;

        boolean covers(boolean french) {
            return this == ALL || (french ? this == FR : this == EN);
        }
    }

    /** Exclusion : le terme {@code termId} n'est pas surligné dans la leçon {@code courseId} servie dans {@code scope}. */
    public record Exclusion(String courseId, Scope scope, String termId, String reason) {
    }

    private final List<Exclusion> exclusions;

    private HighlightExclusions(List<Exclusion> exclusions) {
        this.exclusions = List.copyOf(exclusions);
    }

    public static HighlightExclusions none() {
        return new HighlightExclusions(List.of());
    }

    /** Lit et valide le fichier ({@code text} null ou vide = aucune exclusion). */
    public static HighlightExclusions parse(String text, Glossary glossary) {
        List<Exclusion> out = new ArrayList<>();
        int number = 0;
        for (String raw : (text == null ? "" : text).split("\\R")) {
            number++;
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            String[] parts = line.split("\\|", 4);
            if (parts.length != 4) {
                throw new IllegalArgumentException("Highlight exclusion line " + number
                        + ": expected <courseId> | <fr|en|all> | <term> | <reason>");
            }
            String courseId = parts[0].strip();
            String scope = parts[1].strip().toUpperCase(Locale.ROOT);
            String term = parts[2].strip();
            String reason = parts[3].strip();
            if (!courseId.matches("[a-z0-9]+(-[a-z0-9]+)*")) {
                throw new IllegalArgumentException("Highlight exclusion line " + number + ": invalid course id");
            }
            if (!Set.of("FR", "EN", "ALL").contains(scope)) {
                throw new IllegalArgumentException("Highlight exclusion line " + number + ": language must be fr, en or all");
            }
            if (reason.isEmpty()) {
                throw new IllegalArgumentException("Highlight exclusion line " + number + ": a reason is required");
            }
            int at = number;
            Glossary.Entry entry = glossary.find(term).orElseThrow(() -> new IllegalArgumentException(
                    "Highlight exclusion line " + at + ": unknown glossary term \"" + term + "\""));
            Exclusion exclusion = new Exclusion(courseId, Scope.valueOf(scope), entry.id(), reason);
            if (out.stream().anyMatch(e -> e.courseId().equals(courseId) && e.termId().equals(entry.id()))) {
                throw new IllegalArgumentException("Highlight exclusion line " + number + ": term \"" + term
                        + "\" already excluded from " + courseId);
            }
            out.add(exclusion);
        }
        return new HighlightExclusions(out);
    }

    public List<Exclusion> all() {
        return exclusions;
    }

    /** Vrai si le terme {@code termId} n'est pas surligné dans la leçon {@code courseId} servie en français ou non. */
    public boolean excludes(String courseId, boolean french, String termId) {
        return exclusions.stream().anyMatch(e -> e.courseId().equals(courseId) && e.termId().equals(termId)
                && e.scope().covers(french));
    }

    /** Entrées de {@code terms} gardées pour la leçon {@code courseId}. */
    public List<Glossary.Entry> filter(String courseId, boolean french, List<Glossary.Entry> terms) {
        return terms.stream().filter(e -> !excludes(courseId, french, e.id())).toList();
    }
}
