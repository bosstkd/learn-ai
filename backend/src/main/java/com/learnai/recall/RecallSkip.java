package com.learnai.recall;

import java.time.Instant;
import java.util.List;

/** Choix « passer le quiz » enregistré (story #28). */
public record RecallSkip(String courseId, int section, List<String> skippedQuestionIds, Instant skippedAt) {
}
