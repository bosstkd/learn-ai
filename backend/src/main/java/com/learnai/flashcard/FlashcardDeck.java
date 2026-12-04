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
     * Session du jour : {@code cards} = cartes dues présentées ; {@code newLater} = nouvelles cartes retenues par
     * le plafond journalier (présentées les jours suivants).
     */
    public record Session(List<DueCard> cards, int newLater) {
    }

    /**
     * Comme {@link #due} mais au plus {@code newAllowed} nouvelles cartes (reste du plafond journalier) : les
     * révisions dues sont toujours toutes présentées ; les nouvelles au-delà attendent les jours suivants (dans
     * l'ordre du parcours, donc les premiers cours d'abord).
     */
    public static Session session(List<String> courseOrder, List<Flashcard> cards, List<ReviewState> states,
                                  Instant now, int newAllowed) {
        List<DueCard> all = due(courseOrder, cards, states, now);
        List<DueCard> kept = new ArrayList<>();
        int fresh = 0;
        int later = 0;
        for (DueCard card : all) {
            if (card.state() != null) {
                kept.add(card);
            } else if (fresh < Math.max(0, newAllowed)) {
                kept.add(card);
                fresh++;
            } else {
                later++;
            }
        }
        return new Session(List.copyOf(kept), later);
    }

    /**
     * Cartes dues parmi {@code cards}, cours dans l'ordre de {@code courseOrder} (ordre du parcours) : d'abord les
     * cartes déjà révisées, de l'échéance la plus ancienne à la plus récente, puis les nouvelles (ordre du parcours,
     * puis de la banque), enfin les répétitions du jour (cartes notées AGAIN/HARD aujourd'hui, de la plus
     * anciennement notée à la plus récente : SM-2 d'origine, story #94). Les cartes des cours absents de
     * {@code courseOrder} et les cartes retirées (story #98) sont ignorées.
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
        List<DueCard> repeats = new ArrayList<>();
        List<Flashcard> ordered = cards.stream().filter(c -> c.active() && rank.containsKey(c.courseId()))
                .sorted(Comparator.<Flashcard>comparingInt(c -> rank.get(c.courseId()))
                        .thenComparingInt(Flashcard::position).thenComparing(Flashcard::id))
                .toList();
        for (Flashcard card : ordered) {
            ReviewState state = byCard.get(card.id());
            if (state == null) {
                fresh.add(new DueCard(card, null));
            } else if (state.isScheduledDue(now)) {
                reviewed.add(new DueCard(card, state));
            } else if (state.isRepeat(now)) {
                repeats.add(new DueCard(card, state));
            }
        }
        reviewed.sort(Comparator.comparing(d -> d.state().dueAt(), Comparator.nullsFirst(Comparator.naturalOrder())));
        List<DueCard> result = new ArrayList<>(reviewed);
        result.addAll(fresh);
        repeats.sort(Comparator.comparing(d -> d.state().lastReviewedAt(),
                Comparator.nullsFirst(Comparator.naturalOrder())));
        result.addAll(repeats);
        return result;
    }
}
