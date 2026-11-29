package com.learnai.roadmap;

import com.learnai.placement.PlacementResultRepository;
import com.learnai.progress.CourseProgress;
import com.learnai.progress.CourseProgressRepository;
import com.learnai.progress.ProgressStatus;
import com.learnai.roadmap.RoadmapResponse.CourseView;
import com.learnai.roadmap.RoadmapResponse.Prerequisite;
import com.learnai.roadmap.RoadmapResponse.Progress;
import com.learnai.roadmap.RoadmapResponse.StepView;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
public class RoadmapService {

    /** Identifiant de la roadmap AI engineer chargée par {@link RoadmapSeeder}. */
    public static final String DEFAULT_ROADMAP_ID = "ai-engineer";

    private final RoadmapRepository roadmapRepository;
    private final StepRepository stepRepository;
    private final CourseRepository courseRepository;
    private final CourseProgressRepository progressRepository;
    private final PlacementResultRepository placementRepository;

    public RoadmapService(RoadmapRepository roadmapRepository, StepRepository stepRepository,
                          CourseRepository courseRepository, CourseProgressRepository progressRepository,
                          PlacementResultRepository placementRepository) {
        this.roadmapRepository = roadmapRepository;
        this.stepRepository = stepRepository;
        this.courseRepository = courseRepository;
        this.progressRepository = progressRepository;
        this.placementRepository = placementRepository;
    }

    /** Charge la roadmap en 5 requêtes indexées, quel que soit le nombre d'étapes et de cours. */
    public RoadmapResponse roadmapFor(String userId) {
        Roadmap roadmap = roadmapRepository.findById(DEFAULT_ROADMAP_ID).orElseThrow(RoadmapNotFoundException::new);
        List<Step> steps = stepRepository.findByRoadmapIdOrderByOrderAsc(roadmap.getId());
        Map<String, List<Course>> coursesByStep = courseRepository.findByRoadmapIdOrderByOrderAsc(roadmap.getId())
                .stream()
                .collect(Collectors.groupingBy(Course::getStepId));
        Map<String, ProgressStatus> progress = new HashMap<>();
        Set<String> byPlacement = new HashSet<>();
        for (CourseProgress p : progressRepository.findByUserId(userId)) {
            progress.merge(p.getCourseId(), p.getStatus(),
                    (a, b) -> a == ProgressStatus.VALIDATED ? a : b);
            if (p.isValidatedByPlacement()) {
                byPlacement.add(p.getCourseId());
            }
        }
        RoadmapResponse.PlacementSummary placement = placementRepository.findById(userId)
                .map(r -> new RoadmapResponse.PlacementSummary(r.levelId(), r.levelTitle(), r.completedAt()))
                .orElse(null);
        return build(roadmap, steps, coursesByStep, progress, byPlacement).withPlacement(placement);
    }

    static RoadmapResponse build(Roadmap roadmap, List<Step> steps, Map<String, List<Course>> coursesByStep,
                                 Map<String, ProgressStatus> progress) {
        return build(roadmap, steps, coursesByStep, progress, Set.of());
    }

    /**
     * Calcule les statuts (fonction pure).
     * <ul>
     *   <li>Étape VALIDATED : tous ses cours sont validés.</li>
     *   <li>Étape LOCKED : l'étape précédente n'est pas validée (la première étape n'est jamais verrouillée).</li>
     *   <li>Étape IN_PROGRESS : au moins un cours commencé ou validé.</li>
     *   <li>Étape AVAILABLE sinon.</li>
     * </ul>
     * Les cours d'une étape verrouillée sont LOCKED, sauf s'ils ont déjà une progression.
     * <p>
     * Prérequis manquants d'une étape verrouillée : cours non validés de l'étape précédente, précédés
     * (si celle-ci est elle-même verrouillée) de ses propres prérequis manquants, dans l'ordre du parcours.
     * Vide pour une étape non verrouillée.
     * <p>
     * {@code validatedByPlacement} : cours validés par le questionnaire de positionnement ; ils comptent comme
     * validés (déblocage, progression) et restent accessibles.
     */
    static RoadmapResponse build(Roadmap roadmap, List<Step> steps, Map<String, List<Course>> coursesByStep,
                                 Map<String, ProgressStatus> progress, Set<String> validatedByPlacement) {
        List<Step> ordered = steps.stream().sorted(Comparator.comparingInt(Step::getOrder)).toList();
        List<StepView> views = new ArrayList<>();
        int validatedTotal = 0;
        int coursesTotal = 0;
        boolean previousValidated = true;
        List<Prerequisite> pending = List.of();
        for (Step step : ordered) {
            List<Course> courses = coursesByStep.getOrDefault(step.getId(), List.of()).stream()
                    .sorted(Comparator.comparingInt(Course::getOrder)).toList();
            int validated = (int) courses.stream()
                    .filter(c -> progress.get(c.getId()) == ProgressStatus.VALIDATED).count();
            boolean touched = courses.stream().anyMatch(c -> progress.containsKey(c.getId()));

            Status status;
            if (validated == courses.size()) {
                status = Status.VALIDATED;
            } else if (!previousValidated) {
                status = Status.LOCKED;
            } else if (touched) {
                status = Status.IN_PROGRESS;
            } else {
                status = Status.AVAILABLE;
            }

            List<CourseView> courseViews = courses.stream()
                    .map(c -> new CourseView(c.getId(), c.getOrder(), c.getTitle(), c.getSummary(),
                            c.getDurationMinutes(), courseStatus(progress.get(c.getId()), status),
                            progress.get(c.getId()) == ProgressStatus.VALIDATED
                                    && validatedByPlacement.contains(c.getId())))
                    .toList();
            List<Prerequisite> missing = status == Status.LOCKED ? pending : List.of();
            views.add(new StepView(step.getId(), step.getOrder(), step.getTitle(), step.getDescription(), status,
                    Progress.of(validated, courses.size()), courseViews, missing));

            if (status == Status.VALIDATED) {
                pending = List.of();
            } else {
                List<Prerequisite> next = new ArrayList<>(missing);
                courses.stream()
                        .filter(c -> progress.get(c.getId()) != ProgressStatus.VALIDATED)
                        .map(c -> new Prerequisite(step.getId(), step.getTitle(), c.getId(), c.getTitle()))
                        .forEach(next::add);
                pending = List.copyOf(next);
            }

            validatedTotal += validated;
            coursesTotal += courses.size();
            previousValidated = status == Status.VALIDATED;
        }
        return new RoadmapResponse(roadmap.getId(), roadmap.getTitle(), roadmap.getDescription(),
                Progress.of(validatedTotal, coursesTotal), views, null);
    }

    private static Status courseStatus(ProgressStatus progress, Status stepStatus) {
        if (progress == ProgressStatus.VALIDATED) {
            return Status.VALIDATED;
        }
        if (progress == ProgressStatus.STARTED) {
            return Status.IN_PROGRESS;
        }
        return stepStatus == Status.LOCKED ? Status.LOCKED : Status.AVAILABLE;
    }
}
