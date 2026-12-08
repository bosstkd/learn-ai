package com.learnai.recall;

import java.time.Instant;

/**
 * Story #125 : rappel « livre fermé » démarré ({@code POST .../recall/start}). Story #126 : {@code closedBook} =
 * les réponses peuvent compter « livre fermé » (false si la section est déjà ouverte dans un autre onglet,
 * {@code openElsewhere}, ou si l'onglet ne s'identifie pas).
 */
public record ClosedBookStart(String courseId, int section, Instant startedAt, boolean closedBook,
                              boolean openElsewhere) {

    public ClosedBookStart(String courseId, int section, Instant startedAt) {
        this(courseId, section, startedAt, true, false);
    }
}
