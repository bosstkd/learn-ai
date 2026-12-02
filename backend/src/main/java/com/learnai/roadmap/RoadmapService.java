package com.learnai.roadmap;

import com.learnai.progress.CourseProgress;
import com.learnai.progress.CourseProgressRepository;
import com.learnai.progress.ProgressStatus;
import com.learnai.roadmap.RoadmapResponse.CourseView;
import com.learnai.roadmap.RoadmapResponse.Prerequisite;
import com.learnai.roadmap.RoadmapResponse.Progress;
import com.learnai.roadmap.RoadmapResponse.RequiredStep;
import com.learnai.roadmap.RoadmapResponse.StepView;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
public class RoadmapService {

    /** Identifiant de la roadmap AI engineer chargée par {@link RoadmapSeeder}. */
    public static final String DEFAULT_ROADMAP_ID = "ai-engineer";

    private final RoadmapRepository roadmapRepository;
    private final CourseProgressRepository progressRepository;
    private final LearnerPlacements placements;
    private final RoadmapCatalog catalog;

    public RoadmapService(RoadmapRepository roadmapRepository, CourseProgressRepository progressRepository,
                          LearnerPlacements placements, RoadmapCatalog catalog) {
        this.roadmapRepository = roadmapRepository;
        this.catalog = catalog;
        this.progressRepository = progressRepository;
        this.placements = placements;
    }

    /** Identifiant de roadmap reçu en paramètre : absent ou vide = {@link #DEFAULT_ROADMAP_ID}. */
    public static String roadmapIdOrDefault(String roadmapId) {
        return roadmapId == null || roadmapId.isBlank() ? DEFAULT_ROADMAP_ID : roadmapId.trim();
    }

    /** Roadmap par défaut ({@link #DEFAULT_ROADMAP_ID}) de l'apprenant. */
    public RoadmapResponse roadmapFor(String userId) {
        return roadmapFor(userId, DEFAULT_ROADMAP_ID);
    }

    /**
     * Roadmap {@code roadmapId} de l'apprenant : 3 requêtes par utilisateur (progression, positionnement,
     * « Skip ») + la structure de la roadmap, en cache ({@link RoadmapCatalog}, 3 requêtes si absente), quel que
     * soit le nombre d'étapes et de cours. Le positionnement et le « Skip » lus sont ceux de cette roadmap.
     *
     * @throws RoadmapNotFoundException roadmap inconnue
     */
    public RoadmapResponse roadmapFor(String userId, String roadmapId) {
        RoadmapCatalog.Structure structure = catalog.structure(roadmapId); // 404 avant toute lecture de l'apprenant
        Optional<LearnerPlacements.Placement> placement = placements.placementOf(userId, roadmapId);
        Set<String> placementCourses = placement.map(LearnerPlacements.Placement::courseIds).orElse(Set.of());
        RoadmapResponse.PlacementSummary summary = placement.map(LearnerPlacements.Placement::summary).orElse(null);
        Instant skippedAt = placements.skippedAt(userId, roadmapId);
        return load(userId, structure, placementCourses)
                .withPlacement(summary, skippedAt, placements.questionnaireAvailable(roadmapId));
    }

    /**
     * Roadmap qui contient le cours {@code courseId}, pour le contrôle d'accès (roadmap par défaut si le cours
     * est inconnu : l'appelant renverra alors 404 via {@code CourseService.requireAccessible}).
     * Sans résumé de positionnement ni date de « Skip » : 2 requêtes par appel (progression, positionnement),
     * la structure venant du cache {@link RoadmapCatalog}.
     */
    public RoadmapResponse roadmapForCourse(String userId, String courseId) {
        return learnerRoadmapForCourse(userId, courseId).current();
    }

    /**
     * Comme {@link #roadmapForCourse}, mais garde les données lues (2 requêtes) pour simuler en mémoire la
     * validation d'un cours ({@link LearnerRoadmap#withCourseValidated}) sans relire la base.
     */
    public LearnerRoadmap learnerRoadmapForCourse(String userId, String courseId) {
        String roadmapId = catalog.roadmapIdOfCourse(courseId).orElse(DEFAULT_ROADMAP_ID);
        Set<String> placementCourses = placements.placementOf(userId, roadmapId)
                .map(LearnerPlacements.Placement::courseIds).orElse(Set.of());
        RoadmapCatalog.Structure structure = catalog.structure(roadmapId);
        EffectiveProgress effective = effectiveProgress(progressRepository.findByUserId(userId), placementCourses);
        return new LearnerRoadmap(structure, effective);
    }

    /**
     * Instantané de la roadmap d'un apprenant (structure + progression effective, lues une seule fois) :
     * {@link #current()} = statuts actuels ; {@link #withCourseValidated} = statuts si le cours était validé par
     * examen (calcul pur, aucune requête).
     */
    public static final class LearnerRoadmap {

        private final RoadmapCatalog.Structure structure;
        private final EffectiveProgress effective;
        private final RoadmapResponse current;

        LearnerRoadmap(RoadmapCatalog.Structure structure, EffectiveProgress effective) {
            this.structure = structure;
            this.effective = effective;
            this.current = build(effective);
        }

        public RoadmapResponse current() {
            return current;
        }

        public RoadmapResponse withCourseValidated(String courseId) {
            Map<String, ProgressStatus> progress = new HashMap<>(effective.progress());
            progress.put(courseId, ProgressStatus.VALIDATED);
            Set<String> byPlacement = new HashSet<>(effective.validatedByPlacement());
            byPlacement.remove(courseId); // la validation par examen prime
            return build(new EffectiveProgress(progress, byPlacement));
        }

        private RoadmapResponse build(EffectiveProgress progress) {
            return RoadmapService.build(structure.roadmap(), structure.steps(), structure.coursesByStep(),
                    progress.progress(), progress.validatedByPlacement());
        }
    }

    /** Identifiants, titres et descriptions des roadmaps disponibles (tri par id). */
    public List<RoadmapSummary> roadmaps() {
        return roadmapRepository.findAll().stream()
                .map(r -> new RoadmapSummary(r.getId(), r.getTitle(), r.getDescription(),
                        DEFAULT_ROADMAP_ID.equals(r.getId())))
                .sorted(Comparator.comparing(RoadmapSummary::id))
                .toList();
    }

    /** Élément de la liste des roadmaps ({@code defaultRoadmap} : celle servie sans paramètre). */
    public record RoadmapSummary(String id, String title, String description, boolean defaultRoadmap) {
    }

    /**
     * Roadmap {@code roadmapId} de l'apprenant si les cours donnés étaient validés par positionnement (sans
     * résumé de positionnement) : permet de calculer le point de départ d'un positionnement avant de
     * l'enregistrer.
     *
     * @throws RoadmapNotFoundException roadmap inconnue
     */
    public RoadmapResponse roadmapFor(String userId, String roadmapId, Set<String> placementCourses) {
        return load(userId, catalog.structure(roadmapId), placementCourses);
    }

    private RoadmapResponse load(String userId, RoadmapCatalog.Structure structure, Set<String> placementCourses) {
        EffectiveProgress effective = effectiveProgress(progressRepository.findByUserId(userId), placementCourses);
        return build(structure.roadmap(), structure.steps(), structure.coursesByStep(), effective.progress(),
                effective.validatedByPlacement());
    }

    /** Progression effective : statuts par cours et cours dont la validation vient du positionnement. */
    record EffectiveProgress(Map<String, ProgressStatus> progress, Set<String> validatedByPlacement) {
    }

    /**
     * Combine (fonction pure) la progression d'apprentissage ({@code course_progress}) et les cours validés par
     * le dernier positionnement ({@code placement_results}, un seul document écrit atomiquement) : un cours du
     * positionnement est VALIDATED et marqué « par positionnement » sauf s'il est déjà validé par examen.
     * Les documents de l'ancien format (source PLACEMENT) ne comptent que pour leur statut antérieur.
     */
    static EffectiveProgress effectiveProgress(List<CourseProgress> learning, Set<String> placementCourses) {
        Map<String, ProgressStatus> progress = new HashMap<>();
        for (CourseProgress p : learning) {
            ProgressStatus status = p.learningStatus();
            if (status != null) {
                progress.merge(p.getCourseId(), status, (a, b) -> a == ProgressStatus.VALIDATED ? a : b);
            }
        }
        Set<String> byPlacement = new HashSet<>();
        for (String courseId : placementCourses) {
            if (progress.get(courseId) != ProgressStatus.VALIDATED) {
                progress.put(courseId, ProgressStatus.VALIDATED);
                byPlacement.add(courseId);
            }
        }
        return new EffectiveProgress(progress, byPlacement);
    }

    static RoadmapResponse build(Roadmap roadmap, List<Step> steps, Map<String, List<Course>> coursesByStep,
                                 Map<String, ProgressStatus> progress) {
        return build(roadmap, steps, coursesByStep, progress, Set.of());
    }

    /**
     * Calcule les statuts (fonction pure) à partir du graphe de prérequis ({@link PrerequisiteGraph}).
     * <ul>
     *   <li>Étape VALIDATED : tous ses cours sont validés et elle en a au moins un (une étape vide, refusée au
     *   chargement mais possible si la base est modifiée à la main, n'est jamais validée : ses suivantes restent
     *   verrouillées).</li>
     *   <li>Étape LOCKED : au moins un de ses modules prérequis n'est pas VALIDATED (prérequis non déclarés =
     *   étape précédente ; la première étape n'est jamais verrouillée).</li>
     *   <li>Étape IN_PROGRESS : au moins un cours commencé ou validé.</li>
     *   <li>Étape AVAILABLE sinon.</li>
     * </ul>
     * Les cours d'une étape verrouillée sont LOCKED, sauf s'ils ont déjà une progression.
     * <p>
     * Prérequis manquants d'une étape verrouillée : pour chaque module prérequis non validé, ses cours non
     * validés (ou, s'il n'a aucun cours, une entrée « module sans cours » : {@link Prerequisite#emptyStep}) et
     * (s'il est lui-même verrouillé) ses propres prérequis manquants ; sans doublon, dans l'ordre du parcours.
     * Jamais vide pour une étape verrouillée ; vide pour une étape non verrouillée.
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
            if (courses.isEmpty()) {
                rank.put(Prerequisite.emptyStepKey(step.getId()), rank.size());
            }
            int validated = (int) courses.stream()
                    .filter(c -> progress.get(c.getId()) == ProgressStatus.VALIDATED).count();
            boolean touched = courses.stream().anyMatch(c -> progress.containsKey(c.getId()));
            List<String> required = graph.prerequisitesOf(step.getId());
            boolean unlocked = required.stream().allMatch(id -> statusById.get(id) == Status.VALIDATED);

            Status status;
            // Une étape sans cours n'est jamais validée (sinon elle débloquerait ses suivantes sans examen).
            if (!courses.isEmpty() && validated == courses.size()) {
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
                                    && validatedByPlacement.contains(c.getId()), c.getDuration()))
                    .toList();
            List<Prerequisite> missing = List.of();
            if (status == Status.LOCKED) {
                Map<String, Prerequisite> union = new LinkedHashMap<>();
                for (String id : required) {
                    blockingById.getOrDefault(id, List.of()).forEach(p -> union.putIfAbsent(p.key(), p));
                }
                missing = union.values().stream()
                        .sorted(Comparator.comparingInt(p -> rank.get(p.key()))).toList();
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
                if (courses.isEmpty()) {
                    // Module sans cours : il bloque ses suivants, il doit donc figurer parmi les manquants.
                    blocking.add(Prerequisite.emptyStep(step.getId(), step.getTitle()));
                }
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
