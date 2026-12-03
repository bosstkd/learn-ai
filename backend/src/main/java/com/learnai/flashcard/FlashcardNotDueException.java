package com.learnai.flashcard;

import java.time.Instant;

/**
 * 409 : la carte n'est pas encore à réviser (déjà révisée aujourd'hui, ou révision simultanée depuis un autre
 * onglet) ; {@code dueAt} = prochaine échéance connue.
 */
public class FlashcardNotDueException extends RuntimeException {

    private final transient Instant dueAt;

    public FlashcardNotDueException(Instant dueAt) {
        super("This flashcard is not due yet.");
        this.dueAt = dueAt;
    }

    public Instant getDueAt() {
        return dueAt;
    }
}
