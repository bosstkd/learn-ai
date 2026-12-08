package com.learnai.recall;

import java.time.Instant;

/** Story #125 : rappel « livre fermé » démarré ({@code POST .../recall/start}). */
public record ClosedBookStart(String courseId, int section, Instant startedAt) {
}
