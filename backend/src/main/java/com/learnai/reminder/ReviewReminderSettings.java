package com.learnai.reminder;

/**
 * Story #32 : préférences de rappel du compte ({@code GET|PUT /api/me/review-reminders}) : {@code enabled},
 * {@code hour} (heure locale 0..23 à partir de laquelle le rappel part), {@code timeZone} (fuseau effectif de
 * l'apprenant, dans lequel l'heure s'entend) et {@code lastSentDay} (jour du dernier rappel, null = jamais).
 */
public record ReviewReminderSettings(boolean enabled, int hour, String timeZone, String lastSentDay) {
}
