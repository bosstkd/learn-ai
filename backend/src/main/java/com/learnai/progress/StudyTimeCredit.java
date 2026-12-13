package com.learnai.progress;

/** Réponse de {@code POST /api/progress/{courseId}/time} (story #63) : secondes créditées (0..déclarées). */
public record StudyTimeCredit(String courseId, int section, long creditedSeconds) {
}
