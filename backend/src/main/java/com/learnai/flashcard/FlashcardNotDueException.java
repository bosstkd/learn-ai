package com.learnai.flashcard;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;
import java.time.Instant;

/**
 * 409 : la carte n'est pas encore à réviser (déjà révisée aujourd'hui, ou révision simultanée depuis un autre
 * onglet) ; {@code dueAt} = prochaine échéance connue.
 */
public class FlashcardNotDueException extends CodedException {

    private final transient Instant dueAt;

    public FlashcardNotDueException(Instant dueAt) {
        super(ErrorCode.FLASHCARD_NOT_DUE);
        this.dueAt = dueAt;
    }

    public Instant getDueAt() {
        return dueAt;
    }
}
