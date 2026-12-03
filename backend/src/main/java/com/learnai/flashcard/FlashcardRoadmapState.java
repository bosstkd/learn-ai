package com.learnai.flashcard;

import com.learnai.roadmap.LearnerFlashcards;
import java.util.Collection;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Cartes dues d'un apprenant (2 requêtes : cartes des cours, états de l'apprenant pour ces cours) ; implémente
 * {@link LearnerFlashcards} pour le tableau de bord. Ne dépend pas de {@code RoadmapService} (qui dépend d'elle).
 */
@Component
public class FlashcardRoadmapState implements LearnerFlashcards {

    private final FlashcardRepository cards;
    private final ReviewStateRepository states;
    private final java.time.Clock clock;

    public FlashcardRoadmapState(FlashcardRepository cards, ReviewStateRepository states, java.time.Clock clock) {
        this.cards = cards;
        this.states = states;
        this.clock = clock;
    }

    @Override
    public int dueCount(String userId, Collection<String> courseIds) {
        return dueCards(userId, courseIds).size();
    }

    /** Cartes dues des cours {@code courseIds} (ordre du parcours) ; aucune requête si la liste est vide. */
    public List<FlashcardDeck.DueCard> dueCards(String userId, Collection<String> courseIds) {
        if (courseIds.isEmpty()) {
            return List.of();
        }
        List<String> ids = List.copyOf(courseIds);
        return FlashcardDeck.due(ids, cards.findByCourseIdIn(ids), states.findByUserIdAndCourseIdIn(userId, ids),
                clock.instant());
    }
}
