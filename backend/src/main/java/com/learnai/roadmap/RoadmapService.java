package com.learnai.roadmap;

import com.learnai.placement.PlacementResultRepository;
import com.learnai.progress.CourseProgress;
import com.learnai.progress.CourseProgressRepository;
import com.learnai.progress.ProgressStatus;
import com.learnai.roadmap.RoadmapResponse.CourseView;
import com.learnai.roadmap.RoadmapResponse.Prerequisite;
import com.learnai.roadmap.RoadmapResponse.Progress;
import com.learnai.roadmap.RoadmapResponse.RequiredStep;
import com.learnai.roadmap.RoadmapResponse.StepView;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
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
     * Calcule les statuts (fonction pure) à partir du graphe de prérequis ({@link PrerequisiteGraph}).
     * <ul>
     *   <li>Étape VALIDATED : tous ses cours sont validés.</li>
     *   <li>Étape LOCKED : au moins un de ses modules prérequis n'est pas VALIDATED (prérequis non déclarés =
     *   étape précédente ; la première étape n'est jamais verrouillée).</li>
     *   <li>Étape IN_PROGRESS : au moins un cours commencé ou validé.</li>
     *   <li>Étape AVAILABLE sinon.</li>
     * </ul>
     * Les cours d'une étape verrouillée sont LOCKED, sauf s'ils ont déjà une progression.
     * <p>
     * Prérequis manquants d'une étape verrouillée : pour chaque module prérequis non validé, ses cours non
     * validés et (s'il est lui-même verrouillé) ses propres prérequis manquants ; sans doublon, dans l'ordre du
     * parcours. Vide pour une étape non verrouillée.
     * <p>
     * {@code validatedByPlacement} : cours validés par le questionnaire de positionnement ; ils comptent comme
     * validés (déblocage, progression) et restent accessibles.
     *
     * @throws IllegalArgumentException graphe de prérequis invalide
     */
    static RoadmapResponse build(Roadmap roadmap, List<Step> steps, Map<String, List<Course>> coursesByStep,
                                 Map<String, ProgressStatus> progress, Set<String> validatedByPlacement) {
        PrerequisiteGraph graph = PrerequisiteGraph.of(steps);
        Map<String, Step> stepsById = new HashMap<>();
        Map<String, Status> statusById = new HashMap<>();
        // Cours non validés d'une étape non validée, plus ses prérequis manquants (pour les étapes suivantes).
        Map<String, List<Prerequisite>> blockingById = new HashMap<>();
        Map<String, Integer> rank = new HashMap<>();
        List<StepView> views = new ArrayList<>();
        int validatedTotal = 0;
        int coursesTotal = 0;
        for (Step step : graph.orderedSteps()) {
            stepsById.put(step.getId(), step);
            List<Course> courses = coursesByStep.getOrDefault(step.getId(), List.of()).stream()
                    .sorted(Comparator.comparingInt(Course::getOrder)).toList();
            for (Course c : courses) {
                rank.put(c.getId(), rank.size());
            }
            int validated = (int) courses.stream()
                    .filter(c -> progress.get(c.getId()) == ProgressStatus.VALIDATED).count();
            boolean touched = courses.stream().anyMatch(c -> progress.containsKey(c.getId()));
            List<String> required = graph.prerequisitesOf(step.getId());
            boolean unlocked = required.stream().allMatch(id -> statusById.get(id) == Status.VALIDATED);

            Status status;
            if (validated == courses.size()) {
                status = Status.VALIDATED;
            } else if (!unlocked) {
                status = Status.LOCKED;
            } else if (touched) {
                status = Status.IN_PROGRESS;
            } else {
                status = Status.AVAILABLE;
            }
            statusById.put(step.getId(), status);

            List<CourseView> courseViews = courses.stream()
                    .map(c -> new CourseView(c.getId(), c.getOrder(), c.getTitle(), c.getSummary(),
                            c.getDurationMinutes(), courseStatus(progress.get(c.getId()), status),
                            progress.get(c.getId()) == ProgressStatus.VALIDATED
                                    && validatedByPlacement.contains(c.getId())))
                    .toList();
            List<Prerequisite> missing = List.of();
            if (status == Status.LOCKED) {
                Map<String, Prerequisite> union = new LinkedHashMap<>();
                for (String id : required) {
                    blockingById.getOrDefault(id, List.of()).forEach(p -> union.putIfAbsent(p.courseId(), p));
                }
                missing = union.values().stream()
                        .sorted(Comparator.comparingInt(p -> rank.get(p.courseId()))).toList();
            }
            List<RequiredStep> requiredSteps = required.stream()
                    .map(id -> new RequiredStep(id, stepsById.get(id).getTitle(),
                            statusById.get(id) == Status.VALIDATED))
                    .toList();
            views.add(new StepView(step.getId(), step.getOrder(), step.getTitle(), step.getDescription(), status,
                    Progress.of(validated, courses.size()), courseViews, missing, requiredSteps));

            if (status != Status.VALIDATED) {
                List<Prerequisite> blocking = new ArrayList<>(missing);
                courses.stream()
                        .filter(c -> progress.get(c.getId()) != ProgressStatus.VALIDATED)
                        .map(c -> new Prerequisite(step.getId(), step.getTitle(), c.getId(), c.getTitle()))
                        .forEach(blocking::add);
                blockingById.put(step.getId(), List.copyOf(blocking));
            }

            validatedTotal += validated;
            coursesTotal += courses.size();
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
