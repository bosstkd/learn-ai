package com.learnai.flashcard;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Paquet d'un apprenant (calcul pur) : les flashcards des cours VALIDÉS (par examen ou par positionnement).
 * Une carte est à réviser si elle n'a jamais été révisée (nouvelle) ou si son échéance est atteinte.
 */
public final class FlashcardDeck {

    private FlashcardDeck() {
    }

    /** Carte due et son état (null = nouvelle). */
    public record DueCard(Flashcard card, ReviewState state) {
    }

    /**
     * Cartes dues parmi {@code cards}, cours dans l'ordre de {@code courseOrder} (ordre du parcours) : d'abord les
     * cartes déjà révisées, de l'échéance la plus ancienne à la plus récente, puis les nouvelles (ordre du parcours,
     * puis de la banque). Les cartes des cours absents de {@code courseOrder} sont ignorées.
     */
    public static List<DueCard> due(List<String> courseOrder, List<Flashcard> cards, List<ReviewState> states,
                                    Instant now) {
        Map<String, Integer> rank = new HashMap<>();
        for (int i = 0; i < courseOrder.size(); i++) {
            rank.putIfAbsent(courseOrder.get(i), i);
        }
        Map<String, ReviewState> byCard = new HashMap<>();
        states.forEach(s -> byCard.put(s.cardId(), s));
        List<DueCard> reviewed = new ArrayList<>();
        List<DueCard> fresh = new ArrayList<>();
        List<Flashcard> ordered = cards.stream().filter(c -> rank.containsKey(c.courseId()))
                .sorted(Comparator.<Flashcard>comparingInt(c -> rank.get(c.courseId()))
                        .thenComparingInt(Flashcard::position).thenComparing(Flashcard::id))
                .toList();
        for (Flashcard card : ordered) {
            ReviewState state = byCard.get(card.id());
            if (state == null) {
                fresh.add(new DueCard(card, null));
            } else if (state.isDue(now)) {
                reviewed.add(new DueCard(card, state));
            }
        }
        reviewed.sort(Comparator.comparing(d -> d.state().dueAt(), Comparator.nullsFirst(Comparator.naturalOrder())));
        List<DueCard> result = new ArrayList<>(reviewed);
        result.addAll(fresh);
        return result;
    }
}
