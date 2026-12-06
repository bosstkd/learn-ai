package com.learnai.exam;

import java.util.Set;

/**
 * Événement Spring (story #103) : des questions de la banque EN BASE ont changé ({@code courseIds}) : enregistrement
 * ou arbitrage depuis l'écran « Admin », modification directe en base constatée par le journal, import au démarrage ;
 * story #111 : aussi la banque de RAPPEL en base ({@link RecallBankSeeder}, {@link RecallBankAdmin}).
 * Écouté par {@code FlashcardSeeder} (les flashcards suivent sans attendre le redémarrage) ; publié APRÈS l'écriture.
 */
public record ExamBankChanged(Set<String> courseIds) {
}
