package com.learnai.dashboard;

import com.learnai.activity.LearningActivity;
import com.learnai.activity.LearningStreak;
import com.learnai.activity.StudyTime;
import com.learnai.activity.WeeklyStudyTime;
import com.learnai.exam.ExamStatistics;
import com.learnai.flashcard.FlashcardRoadmapState;
import com.learnai.quiz.WeeklyQuizService;
import com.learnai.roadmap.LearnerReviews;
import com.learnai.roadmap.RoadmapResponse;
import com.learnai.roadmap.RoadmapService;
import com.learnai.user.LearnerTimeZones;
import com.learnai.user.LearnerZone;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Tableau de bord (story #29) : assemble la progression de la roadmap ({@link RoadmapService#progressOf}, 2
 * lectures + structure en cache), l'agrégation des tentatives d'examen ({@link ExamStatistics}, 1 agrégation), les
 * jours d'apprentissage ({@link LearningActivity#history}, 1 lecture indexée) réduits en série
 * ({@link LearningStreak#of}), les flashcards dues ({@link FlashcardRoadmapState}, 1 lecture) et les révisions
 * d'examen dues (1 lecture) ; ces deux dernières seulement si un cours est validé. Story #44 : modules validés,
 * action principale (révisions du jour sinon prochaine leçon) et prochaine leçon, calculés par {@link DashboardPlan}
 * (pur, sans lecture supplémentaire). Story #48 : état du quiz hebdomadaire (1 lecture si au moins 2 modules
 * validés). Story #63 : scores par module (même agrégation par cours que le résumé) et temps de la semaine
 * (1 agrégation sur {@code study_time}).
 */
@Service
public class DashboardService {

    private final RoadmapService roadmaps;
    private final ExamStatistics exams;
    private final LearningActivity activity;
    private final FlashcardRoadmapState flashcards;
    private final LearnerReviews reviews;
    private final LearnerTimeZones zones;
    private final WeeklyQuizService weeklyQuiz;
    private final Clock clock;
    private StudyTime studyTime;

    /** Story #63 : temps d'apprentissage de la semaine (facultatif : absent = 0). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setStudyTime(StudyTime studyTime) {
        this.studyTime = studyTime;
    }

    public DashboardService(RoadmapService roadmaps, ExamStatistics exams, LearningActivity activity,
                            FlashcardRoadmapState flashcards, LearnerReviews reviews, LearnerTimeZones zones,
                            WeeklyQuizService weeklyQuiz, Clock clock) {
        this.weeklyQuiz = weeklyQuiz;
        this.roadmaps = roadmaps;
        this.exams = exams;
        this.activity = activity;
        this.flashcards = flashcards;
        this.reviews = reviews;
        this.zones = zones;
        this.clock = clock;
    }

    /**
     * @param timeZone en-tête {@code X-Time-Zone} du navigateur : retenu comme fuseau de l'apprenant s'il n'en a
     *                 pas encore (règles de {@link LearnerTimeZones#remember}) ; il définit « aujourd'hui »
     * @throws com.learnai.roadmap.RoadmapNotFoundException roadmap inconnue (404)
     * @throws com.learnai.user.InvalidTimeZoneException fuseau invalide (400)
     */
    public Dashboard dashboard(String userId, String roadmapId, String timeZone) {
        LearnerTimeZones.parse(timeZone); // 400 avant toute lecture
        RoadmapResponse roadmap = roadmaps.progressOf(userId, RoadmapService.roadmapIdOrDefault(roadmapId));
        LearnerZone zone = zones.remember(userId, timeZone);
        List<String> courseIds = roadmap.steps().stream()
                .flatMap(s -> s.courses().stream()).map(RoadmapResponse.CourseView::id).toList();
        List<String> validated = RoadmapService.validatedCourseIds(roadmap);
        LocalDate today = LocalDate.ofInstant(clock.instant(), zone.zone());
        LearningActivity.History history = activity.history(userId);
        LearningStreak streak = LearningStreak.of(history.days(), today, history.rebuiltUntil());
        int flashcardsDue = validated.isEmpty() ? 0 : flashcards.session(userId, validated, zone).cards().size();
        List<RoadmapResponse.DueReview> examReviews = validated.isEmpty() ? List.of()
                : RoadmapService.dueReviews(roadmap, reviews.dueReviews(userId, validated));
        int examReviewsDue = examReviews.size();
        DashboardAction nextLesson = DashboardPlan.nextLesson(roadmap);
        DashboardAction primary = DashboardPlan.primary(flashcardsDue, examReviewsDue,
                examReviews.isEmpty() ? null : examReviews.get(0), nextLesson);
        // story #63 : UNE agrégation par cours sert au résumé global ET aux scores par module
        List<ExamStatistics.CourseScores> perCourse = exams.byCourse(userId, courseIds);
        WeeklyStudyTime week = studyTime == null ? WeeklyStudyTime.of(today, List.of())
                : studyTime.week(userId, today);
        return new Dashboard(roadmap.id(), roadmap.title(), roadmap.progress(), ExamStatistics.summaryOf(perCourse),
                streak, zone.zone().getId(), flashcardsDue, examReviewsDue, DashboardPlan.modules(roadmap), primary,
                nextLesson, weeklyQuiz.status(userId, roadmap, zone), DashboardPlan.moduleScores(roadmap, perCourse),
                week);
    }
}
