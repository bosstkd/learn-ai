package com.learnai.progress;

import com.learnai.activity.StudySource;
import com.learnai.activity.StudyTime;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * Corps de {@code POST /api/study-time/activity} (story #157) : secondes ACTIVES passées sur une activité sans mesure
 * serveur depuis la déclaration précédente (1..{@link StudyTime#MAX_REPORT_SECONDS}).
 */
public record ActivityTimeReport(
        @NotNull(message = "Activity is required.")
        @Pattern(regexp = "WEEKLY_QUIZ|REVIEW_QUIZ|GLOSSARY|CODE_EXERCISE", message = "Unknown activity.")
        String activity,
        @NotNull(message = "Seconds are required.") @Min(value = 1, message = "Seconds must be between 1 and 300.")
        @Max(value = StudyTime.MAX_REPORT_SECONDS, message = "Seconds must be between 1 and 300.") Integer seconds) {

    /** Origine enregistrée de l'activité (pur). */
    public static StudySource sourceOf(String activity) {
        return switch (activity) {
            case "WEEKLY_QUIZ", "REVIEW_QUIZ" -> StudySource.QUIZ;
            case "GLOSSARY" -> StudySource.GLOSSARY;
            case "CODE_EXERCISE" -> StudySource.PRACTICE;
            default -> throw new IllegalArgumentException(activity);
        };
    }
}
