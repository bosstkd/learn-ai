package com.learnai.activity;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Story #63 : temps d'apprentissage de la semaine en cours (lundi -> dimanche, fuseau de l'apprenant) :
 * {@code totalSeconds}, un élément par jour ({@code days}, 7, du lundi au dimanche) et le détail par origine
 * ({@code bySource}, toutes les origines présentes, 0 compris).
 */
public record WeeklyStudyTime(LocalDate weekStart, LocalDate weekEnd, long totalSeconds, List<Day> days,
                              Map<StudySource, Long> bySource) {

    /** Jour de la semaine : secondes de toutes origines. */
    public record Day(LocalDate day, long seconds) {
    }

    /** Ligne agrégée : secondes d'un jour et d'une origine. */
    public record Row(String day, StudySource source, long seconds) {
    }

    /** Lundi de la semaine de {@code today}. */
    public static LocalDate weekStart(LocalDate today) {
        return today.minusDays(today.getDayOfWeek().getValue() - 1L);
    }

    /** Assemblage PUR des lignes agrégées (lignes hors semaine ou négatives ignorées). */
    public static WeeklyStudyTime of(LocalDate today, List<Row> rows) {
        LocalDate start = weekStart(today);
        long[] perDay = new long[7];
        Map<StudySource, Long> bySource = new EnumMap<>(StudySource.class);
        for (StudySource s : StudySource.values()) {
            bySource.put(s, 0L);
        }
        long total = 0;
        for (Row row : rows) {
            if (row.day() == null || row.source() == null || row.seconds() <= 0) {
                continue;
            }
            LocalDate day;
            try {
                day = LocalDate.parse(row.day());
            } catch (RuntimeException e) {
                continue;
            }
            long index = day.toEpochDay() - start.toEpochDay();
            if (index < 0 || index > 6) {
                continue;
            }
            perDay[(int) index] += row.seconds();
            bySource.merge(row.source(), row.seconds(), Long::sum);
            total += row.seconds();
        }
        List<Day> days = new ArrayList<>(7);
        for (int i = 0; i < 7; i++) {
            days.add(new Day(start.plusDays(i), perDay[i]));
        }
        return new WeeklyStudyTime(start, start.plusDays(6), total, List.copyOf(days), Map.copyOf(bySource));
    }
}
