package com.learnai.reminder;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** Story #32 : {@code PUT /api/me/review-reminders {enabled, hour}} (heure locale 0..23). */
public record ReviewReminderRequest(@NotNull Boolean enabled, @NotNull @Min(0) @Max(23) Integer hour) {
}
