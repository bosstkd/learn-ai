package com.learnai.dashboard;

import com.learnai.activity.LearningStreak;
import com.learnai.exam.ExamStatistics;
import com.learnai.quiz.WeeklyQuizStatus;
import com.learnai.roadmap.RoadmapResponse;

/**
 * Tableau de bord de progression de l'apprenant (story #29, {@code GET /api/dashboard}) pour une roadmap :
 * cours validés sur le total ({@code courses}, mêmes règles que la roadmap, positionnement compris), statistiques
 * d'examens ({@code exams}, cours de cette roadmap), série de jours d'apprentissage ({@code streak}, toutes
 * roadmaps, jours du fuseau {@code timeZone}), flashcards dues aujourd'hui et révisions d'examen dues.
 * Story #44 : {@code modules} (modules validés sur le total), {@code primaryAction} (révisions du jour, sinon
 * prochaine leçon) et {@code nextLesson} (prochaine leçon, toujours renseignée) ; voir {@link DashboardPlan}.
 * Story #48 : {@code weeklyQuiz} = état du quiz de rappel hebdomadaire des modules validés.
 */
public record Dashboard(String roadmapId, String roadmapTitle, RoadmapResponse.Progress courses,
                        ExamStatistics.Summary exams, LearningStreak streak, String timeZone, int flashcardsDue,
                        int examReviewsDue, DashboardPlan.ModuleProgress modules, DashboardAction primaryAction,
                        DashboardAction nextLesson, WeeklyQuizStatus weeklyQuiz) {
}
