package com.learnai.flashcard;

import java.text.Normalizer;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Cartes RENOMMÉES (calcul pur, story #98) : une carte du catalogue dont l'identifiant n'existe pas encore en base
 * reprend l'historique de révision d'une carte en base que le catalogue ne contient plus :
 * <ol>
 *   <li>déclaré : un ancien identifiant de la carte ({@code formerIds} de la question d'examen) ;</li>
 *   <li>sinon déduit : même cours et même recto (casse, espaces et ponctuation finale ignorés), à condition que
 *   la correspondance soit UNIQUE dans les deux sens (deux candidats => aucun renommage).</li>
 * </ol>
 * Une carte retirée peut servir d'ancienne carte (renommage après un retrait) ; une carte nouvelle n'en reprend
 * qu'une, et une ancienne carte n'est reprise qu'une fois.
 */
public final class FlashcardRenames {

    private FlashcardRenames() {
    }

    /**
     * @param wanted cartes du catalogue
     * @param existing cartes en base (retirées comprises)
     * @param declared anciens identifiants DE CARTE déclarés, par identifiant de carte du catalogue
     * @return identifiant de l'ancienne carte, par identifiant de la nouvelle (ordre du catalogue)
     */
    public static Map<String, String> detect(List<Flashcard> wanted, Collection<Flashcard> existing,
                                             Map<String, List<String>> declared) {
        Map<String, Flashcard> byId = new HashMap<>();
        existing.forEach(c -> byId.put(c.id(), c));
        Set<String> wantedIds = new HashSet<>();
        wanted.forEach(c -> wantedIds.add(c.id()));
        Map<String, String> renames = new LinkedHashMap<>();
        Set<String> taken = new HashSet<>();
        List<Flashcard> added = wanted.stream().filter(c -> !byId.containsKey(c.id())).toList();
        for (Flashcard card : added) {
            for (String former : declared.getOrDefault(card.id(), List.of())) {
                Flashcard old = byId.get(former);
                if (old != null && !wantedIds.contains(former) && old.courseId().equals(card.courseId())
                        && taken.add(former)) {
                    renames.put(card.id(), former);
                    break;
                }
            }
        }
        List<Flashcard> gone = existing.stream()
                .filter(c -> !wantedIds.contains(c.id()) && !taken.contains(c.id())).toList();
        for (Flashcard card : added) {
            if (renames.containsKey(card.id())) {
                continue;
            }
            List<Flashcard> candidates = gone.stream().filter(old -> sameCard(old, card)).toList();
            if (candidates.size() != 1) {
                continue;
            }
            Flashcard old = candidates.get(0);
            long rivals = added.stream().filter(other -> !renames.containsKey(other.id()) && sameCard(old, other))
                    .count();
            if (rivals == 1 && taken.add(old.id())) {
                renames.put(card.id(), old.id());
            }
        }
        return renames;
    }

    private static boolean sameCard(Flashcard old, Flashcard card) {
        return old.courseId().equals(card.courseId()) && normalized(old.front()).equals(normalized(card.front()));
    }

    /** Recto comparé : minuscules, espaces réduits, ponctuation finale retirée. */
    static String normalized(String text) {
        String value = Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFC)
                .toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
        return value.replaceAll("[\\s.?!:;]+$", "");
    }
}
