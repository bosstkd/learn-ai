package com.learnai.roadmap;

/**
 * Durée estimée d'un cours, en minutes, détaillée : lecture des sections, pratique (reproduire et modifier les
 * exemples de code) et examen. Le total ({@link #totalMinutes()}) est la durée affichée dans la roadmap et sur
 * la page du cours ({@code durationMinutes}). Chaque part vient d'une source ({@link CourseDurations}) : le
 * contenu pour la lecture et la pratique, l'examen pour l'examen.
 */
public record CourseDuration(int readingMinutes, int practiceMinutes, int examMinutes) {

    public static final CourseDuration NONE = new CourseDuration(0, 0, 0);

    public CourseDuration {
        if (readingMinutes < 0 || practiceMinutes < 0 || examMinutes < 0) {
            throw new IllegalArgumentException("Durations cannot be negative.");
        }
    }

    public static CourseDuration content(int readingMinutes, int practiceMinutes) {
        return new CourseDuration(readingMinutes, practiceMinutes, 0);
    }

    public static CourseDuration exam(int examMinutes) {
        return new CourseDuration(0, 0, examMinutes);
    }

    /** Durée totale (lecture + pratique + examen). */
    public int totalMinutes() {
        return readingMinutes + practiceMinutes + examMinutes;
    }

    /** Somme part par part (combinaison des sources). */
    public CourseDuration plus(CourseDuration other) {
        return other == null ? this : new CourseDuration(readingMinutes + other.readingMinutes,
                practiceMinutes + other.practiceMinutes, examMinutes + other.examMinutes);
    }
}
