package com.learnai.progress;

import com.learnai.activity.StudyTime;
import com.learnai.course.CourseReadingService;
import com.learnai.course.CourseService;
import com.learnai.course.SectionNotFoundException;
import com.learnai.roadmap.RoadmapService;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Story #63 : temps passé PAR SECTION ({@code POST /api/progress/{courseId}/time {section, seconds}}). Mêmes
 * contrôles que la lecture du cours (403 verrouillé, 404 inconnu), 404 {@code Section not found.} si la section
 * n'existe pas, 400 errors{section|seconds} ; crédit plafonné par {@link StudyTime#creditReading}. Story #157 :
 * {@code POST /api/study-time/activity {activity, seconds}} pour les activités sans mesure serveur.
 */
@RestController
public class StudyTimeController {

    private final RoadmapService roadmaps;
    private final CourseReadingService readings;
    private final StudyTime studyTime;

    public StudyTimeController(RoadmapService roadmaps, CourseReadingService readings, StudyTime studyTime) {
        this.roadmaps = roadmaps;
        this.readings = readings;
        this.studyTime = studyTime;
    }

    @PostMapping("/api/progress/{courseId}/time")
    public StudyTimeCredit report(@AuthenticationPrincipal String userId, @PathVariable String courseId,
                                  @Valid @RequestBody StudyTimeReport report) {
        CourseService.requireAccessible(roadmaps.roadmapForCourse(userId, courseId), courseId);
        if (!readings.sectionTitles(courseId).containsKey(report.section())) {
            throw new SectionNotFoundException();
        }
        long credited = studyTime.creditReading(userId, courseId, report.section(), report.seconds());
        return new StudyTimeCredit(courseId, report.section(), credited);
    }

    /**
     * Story #157 : temps actif d'une activité sans mesure serveur (quiz hebdomadaire, quiz mixte, glossaire, exercice
     * de code), plafonné par la même horloge que la lecture ; 400 errors{activity|seconds}.
     */
    @PostMapping("/api/study-time/activity")
    public ActivityTimeCredit reportActivity(@AuthenticationPrincipal String userId,
                                             @Valid @RequestBody ActivityTimeReport report) {
        var source = ActivityTimeReport.sourceOf(report.activity());
        return new ActivityTimeCredit(report.activity(), source,
                studyTime.creditActivity(userId, source, report.seconds()));
    }
}
