package com.learnai.placement;

import com.learnai.placement.PlacementResponse.GoalView;
import com.learnai.placement.PlacementResponse.LevelView;
import com.learnai.placement.PlacementResult.CourseRef;
import com.learnai.placement.PlacementResult.StartingPoint;
import com.learnai.progress.CourseProgress;
import com.learnai.progress.CourseProgressRepository;
import com.learnai.progress.ProgressSource;
import com.learnai.progress.ProgressStatus;
import com.learnai.roadmap.Course;
import com.learnai.roadmap.CourseRepository;
import com.learnai.roadmap.RoadmapResponse;
import com.learnai.roadmap.RoadmapResponse.CourseView;
import com.learnai.roadmap.RoadmapResponse.StepView;
import com.learnai.roadmap.RoadmapService;
import com.learnai.roadmap.Status;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * Passage du questionnaire de positionnement : calcule le niveau de départ, marque les cours maîtrisés
 * « validés par positionnement » et mémorise le résultat. Refaire le questionnaire annule d'abord les
 * validations par positionnement précédentes (les cours validés par examen ne sont jamais touchés).
 */
@Service
public class PlacementService {

    private final PlacementQuestionnaire questionnaire;
    private final PlacementResultRepository resultRepository;
    private final CourseProgressRepository progressRepository;
    private final CourseRepository courseRepository;
    private final RoadmapService roadmapService;
    private final Clock clock;

    public PlacementService(PlacementQuestionnaire questionnaire, PlacementResultRepository resultRepository,
                            CourseProgressRepository progressRepository, CourseRepository courseRepository,
                            RoadmapService roadmapService, Clock clock) {
        this.questionnaire = questionnaire;
        this.resultRepository = resultRepository;
        this.progressRepository = progressRepository;
        this.courseRepository = courseRepository;
        this.roadmapService = roadmapService;
        this.clock = clock;
    }

    public QuestionnaireResponse questionnaire() {
        return QuestionnaireResponse.of(questionnaire.definition());
    }

    public PlacementResponse resultFor(String userId) {
        return toResponse(resultRepository.findById(userId).orElseThrow(PlacementNotFoundException::new));
    }

    public PlacementResponse submit(String userId, Map<String, String> answers) {
        PlacementDefinition definition = questionnaire.definition();
        List<Course> courses = courseRepository.findByRoadmapIdOrderByOrderAsc(RoadmapService.DEFAULT_ROADMAP_ID);
        Map<String, List<String>> coursesByStep = courses.stream().collect(Collectors.groupingBy(
                Course::getStepId, LinkedHashMap::new, Collectors.mapping(Course::getId, Collectors.toList())));
        // Validation des réponses avant toute écriture.
        PlacementAssessment assessment = PlacementRules.evaluate(definition, answers, coursesByStep);
        Instant now = clock.instant();

        revertPreviousPlacement(userId, now);
        Map<String, CourseProgress> existing = progressRepository.findByUserId(userId).stream()
                .collect(Collectors.toMap(CourseProgress::getCourseId, Function.identity(), (a, b) -> a));
        Map<String, Course> courseById = courses.stream().collect(Collectors.toMap(Course::getId, Function.identity()));
        List<CourseRef> validated = new ArrayList<>();
        for (String courseId : assessment.coursesToValidate()) {
            CourseProgress progress = existing.get(courseId);
            if (progress != null && progress.getStatus() == ProgressStatus.VALIDATED) {
                continue; // déjà validé par examen
            }
            if (progress == null) {
                progress = new CourseProgress(userId, courseId, ProgressStatus.VALIDATED, now, ProgressSource.PLACEMENT);
            } else {
                progress.validateByPlacement(now);
            }
            progressRepository.save(progress);
            validated.add(new CourseRef(courseId, courseById.get(courseId).getTitle()));
        }

        PlacementResult result = new PlacementResult(userId, definition.id(), Map.copyOf(answers),
                assessment.goal().id(), assessment.level().id(), assessment.level().title(), assessment.domains(),
                List.copyOf(validated), startingPoint(roadmapService.roadmapFor(userId)), now);
        resultRepository.save(result);
        return toResponse(result);
    }

    private void revertPreviousPlacement(String userId, Instant now) {
        for (CourseProgress p : progressRepository.findByUserIdAndSource(userId, ProgressSource.PLACEMENT)) {
            if (p.revertPlacement(now)) {
                progressRepository.save(p);
            } else {
                progressRepository.delete(p);
            }
        }
    }

    /** Premier cours non validé de la première étape non validée (toujours accessible). */
    static StartingPoint startingPoint(RoadmapResponse roadmap) {
        for (StepView step : roadmap.steps()) {
            if (step.status() == Status.VALIDATED) {
                continue;
            }
            for (CourseView course : step.courses()) {
                if (course.status() != Status.VALIDATED) {
                    return new StartingPoint(step.id(), step.title(), course.id(), course.title());
                }
            }
        }
        return null;
    }

    private PlacementResponse toResponse(PlacementResult r) {
        PlacementDefinition d = questionnaire.definition();
        LevelView level = d.levels().stream().filter(l -> l.id().equals(r.levelId())).findFirst()
                .map(l -> new LevelView(l.id(), l.title(), l.description()))
                .orElse(new LevelView(r.levelId(), r.levelTitle(), ""));
        GoalView goal = d.goalQuestion().options().stream().filter(o -> o.id().equals(r.goalId())).findFirst()
                .map(o -> new GoalView(o.id(), o.label(), o.focus()))
                .orElse(new GoalView(r.goalId(), r.goalId(), ""));
        return new PlacementResponse(level, goal, r.domains(), r.placementCourses(), r.startingPoint(), r.completedAt(),
                PlacementRules.MASTERY_THRESHOLD_PERCENT);
    }
}
