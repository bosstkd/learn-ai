package com.learnai.activity;

import java.time.LocalDate;
import java.util.ArrayList;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Série de jours d'apprentissage consécutifs (story #29), calcul PUR à partir des jours actifs de l'apprenant
 * (fuseau de l'apprenant) et du jour courant.
 * <ul>
 *   <li>{@code current} : jours consécutifs se terminant aujourd'hui ; si rien n'a encore été fait aujourd'hui, la
 *   série se termine hier et reste en cours ({@code activeToday} faux : à prolonger aujourd'hui) ; 0 si le dernier
 *   jour actif est avant-hier ou plus ancien ;</li>
 *   <li>{@code longest} : plus longue série jamais atteinte ({@code >= current}) ;</li>
 *   <li>{@code week} : les {@link #WEEK_DAYS} derniers jours (le plus ancien d'abord, aujourd'hui en dernier).</li>
 * </ul>
 * Les jours postérieurs à {@code today} (changement de fuseau) sont ignorés.
 * <p>
 * Story #62 : un jour ne compte que si l'apprenant y a RÉVISÉ ou TERMINÉ une section ({@link #STREAK_KINDS},
 * {@link #counts}) ; afficher une section déjà lue ou passer un quiz de fin de section ne suffit pas. Un jour
 * calendaire sans activité remet la série à zéro (dès le surlendemain : la veille reste prolongeable aujourd'hui).
 * Le jour d'une action est la date civile du fuseau effectif de l'apprenant AU MOMENT de l'action ; « aujourd'hui »
 * = date civile de son fuseau actuel ({@link #at}).
 * {@code rebuiltUntil} (story #113) : dernier jour RECONSTITUÉ depuis des traces partielles ({@link LearningDay#rebuilt}),
 * {@code null} si aucun : jusqu'à ce jour, des jours actifs peuvent manquer (séries peut-être plus courtes que la
 * réalité) ; l'interface le signale.
 */
public record LearningStreak(int current, int longest, boolean activeToday, int totalActiveDays,
                             LocalDate lastActiveDay, List<DayActivity> week, LocalDate rebuiltUntil) {

    public static final int WEEK_DAYS = 7;

    /**
     * Story #62 : actions qui font compter un jour dans la série : révisions (flashcard notée, réponse au quiz de
     * révision ou au quiz de fin de section, examen passé) et section terminée.
     */
    public static final Set<ActivityKind> STREAK_KINDS = Set.copyOf(EnumSet.of(ActivityKind.FLASHCARD_REVIEW,
            ActivityKind.REVIEW_QUIZ_ANSWER, ActivityKind.RECALL_ANSWER, ActivityKind.EXAM_ATTEMPT,
            ActivityKind.SECTION_COMPLETED));

    /** Story #62 (pur) : un jour aux actions {@code kinds} (noms d'{@link ActivityKind}) compte-t-il ? */
    public static boolean counts(Collection<String> kinds) {
        if (kinds == null) {
            return false;
        }
        for (String kind : kinds) {
            for (ActivityKind k : STREAK_KINDS) {
                if (k.name().equals(kind)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Story #62 (pur) : série à l'instant {@code now} pour un apprenant dont le fuseau actuel est {@code zone}. */
    public static LearningStreak at(Collection<LocalDate> activeDays, Instant now, ZoneId zone) {
        return of(activeDays, LocalDate.ofInstant(now, zone));
    }

    /** Un jour de la semaine affichée. */
    public record DayActivity(LocalDate day, boolean active) {
    }

    /** Série sans jour reconstitué. */
    public static LearningStreak of(Collection<LocalDate> activeDays, LocalDate today) {
        return of(activeDays, today, null);
    }

    /** Série ; {@code rebuiltUntil} postérieur à {@code today} est ignoré comme les jours actifs. */
    public static LearningStreak of(Collection<LocalDate> activeDays, LocalDate today, LocalDate rebuiltUntil) {
        TreeSet<LocalDate> days = new TreeSet<>();
        for (LocalDate d : activeDays) {
            if (d != null && !d.isAfter(today)) {
                days.add(d);
            }
        }
        boolean activeToday = days.contains(today);
        int current = 0;
        LocalDate cursor = activeToday ? today : today.minusDays(1);
        while (days.contains(cursor)) {
            current++;
            cursor = cursor.minusDays(1);
        }
        int longest = 0;
        int run = 0;
        LocalDate previous = null;
        for (LocalDate d : days) {
            run = previous != null && previous.plusDays(1).equals(d) ? run + 1 : 1;
            longest = Math.max(longest, run);
            previous = d;
        }
        List<DayActivity> week = new ArrayList<>(WEEK_DAYS);
        for (int i = WEEK_DAYS - 1; i >= 0; i--) {
            LocalDate d = today.minusDays(i);
            week.add(new DayActivity(d, days.contains(d)));
        }
        return new LearningStreak(current, longest, activeToday, days.size(), days.isEmpty() ? null : days.last(),
                List.copyOf(week), rebuiltUntil == null || rebuiltUntil.isAfter(today) ? null : rebuiltUntil);
    }
}
