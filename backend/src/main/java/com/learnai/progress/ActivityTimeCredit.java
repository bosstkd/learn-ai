package com.learnai.progress;

import com.learnai.activity.StudySource;

/** Réponse de {@code POST /api/study-time/activity} (story #157) : origine enregistrée et secondes créditées. */
public record ActivityTimeCredit(String activity, StudySource source, long creditedSeconds) {
}
