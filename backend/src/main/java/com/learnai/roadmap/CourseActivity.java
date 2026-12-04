package com.learnai.roadmap;

import java.time.Instant;

/**
 * Où en est l'apprenant dans la lecture d'un cours (story #25) : dernière section ouverte ({@code lastSection},
 * numéro de section à partir de 1) et date de cette ouverture, nombre de sections lues et nombre de sections du
 * cours au moment de la dernière ouverture. Sert au bouton « Continue » de la roadmap et à l'indicateur
 * « sections lues ».
 */
public record CourseActivity(int lastSection, Instant lastSectionAt, int sectionsRead, int totalSections) {
}
