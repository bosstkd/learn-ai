package com.learnai.roadmap;

import java.util.Collection;

/**
 * Flashcards à réviser aujourd'hui (répétition espacée SM-2), telles que le tableau de bord les compte. Interface
 * définie dans {@code roadmap} et implémentée dans {@code flashcard} ({@code flashcard.FlashcardRoadmapState}) :
 * le package {@code roadmap} ne dépend pas de {@code flashcard}.
 */
public interface LearnerFlashcards {

    /** Nombre de cartes dues des cours {@code courseIds} (validés) ; aucune requête si la liste est vide. */
    int dueCount(String userId, Collection<String> courseIds);
}
