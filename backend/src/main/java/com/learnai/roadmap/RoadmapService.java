package com.learnai.roadmap;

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
    private final LearnerProgress learnerProgress;
    private final LearnerPlacements placements;
    private final LearnerReviews reviews;
    private final LearnerFlashcards flashcards;
    private final RoadmapCatalog catalog;

    public RoadmapService(RoadmapRepository roadmapRepository, LearnerProgress learnerProgress,
                          LearnerPlacements placements, LearnerReviews reviews, LearnerFlashcards flashcards,
                          RoadmapCatalog catalog) {
        this.reviews = reviews;
        this.flashcards = flashcards;
        this.roadmapRepository = roadmapRepository;
        this.catalog = catalog;
        this.learnerProgress = learnerProgress;
        this.placements = placements;
    }

    /** Identifiant de roadmap reçu en paramètre : absent ou vide = {@link #DEFAULT_ROADMAP_ID}. */
    public static String roadmapIdOrDefault(String roadmapId) {
        return roadmapId == null || roadmapId.isBlank() ? DEFAULT_ROADMAP_ID : roadmapId.trim();
    }

    /**
     * Story #153 : cours servis aux apprenants sur cette roadmap (publiés, dans un module visible), d'après la
     * structure en cache. @throws RoadmapNotFoundException roadmap inconnue
     */
    public Set<String> servedCourseIds(String roadmapId) {
        return catalog.structure(roadmapIdOrDefault(roadmapId)).coursesByStep().values().stream()
                .flatMap(List::stream).map(Course::getId).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    /** Roadmap par défaut ({@link #DEFAULT_ROADMAP_ID}) de l'apprenant. */
    public RoadmapResponse roadmapFor(String userId) {
        return roadmapFor(userId, DEFAULT_ROADMAP_ID);
    }

    /**
     * Roadmap {@code roadmapId} de l'apprenant : 3 requêtes par utilisateur (progression, positionnement,
     * « Skip ») + 1 pour les révisions dues et 2 pour le nombre de flashcards dues s'il a validé au moins un cours
     * de la roadmap (données de ces cours seulement, filtrées côté serveur) + la structure de la roadmap, en cache ({@link RoadmapCatalog}, 3 requêtes si absente), quel que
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
        RoadmapResponse roadmap = load(userId, structure, placementCourses)
                .withPlacement(summary, skippedAt, placements.questionnaireAvailable(roadmapId));
        List<String> validated = validatedCourseIds(roadmap);
        return roadmap.withReviews(dueReviews(roadmap, reviews.dueReviews(userId, validated)))
                .withFlashcardsDue(flashcards.dueCount(userId, validated));
    }

    /**
     * Statuts de la roadmap {@code roadmapId} pour l'apprenant, sans résumé de positionnement, révisions ni
     * flashcards : 2 requêtes (progression, positionnement) + la structure en cache.
     *
     * @throws RoadmapNotFoundException roadmap inconnue
     */
    public RoadmapResponse progressOf(String userId, String roadmapId) {
        RoadmapCatalog.Structure structure = catalog.structure(roadmapId);
        return load(userId, structure, placementCoursesOf(userId, roadmapId));
    }

    /** Cours VALIDATED de la roadmap (seuls ceux-là peuvent avoir une révision affichée), dans l'ordre du parcours. */
    public static List<String> validatedCourseIds(RoadmapResponse roadmap) {
        List<String> ids = new ArrayList<>();
        for (StepView step : roadmap.steps()) {
            for (CourseView course : step.courses()) {
                if (course.status() == Status.VALIDATED) {
                    ids.add(course.id());
                }
            }
        }
        return ids;
    }

    /**
     * Révisions dues des cours de cette roadmap qui sont validés (fonction pure), triées par date prévue puis
     * ordre du parcours.
     */
    public static List<RoadmapResponse.DueReview> dueReviews(RoadmapResponse roadmap, List<LearnerReviews.Review> due) {
        Map<String, LearnerReviews.Review> byCourse = new HashMap<>();
        due.forEach(r -> byCourse.put(r.courseId(), r));
        List<RoadmapResponse.DueReview> result = new ArrayList<>();
        for (StepView step : roadmap.steps()) {
            for (CourseView course : step.courses()) {
                LearnerReviews.Review review = byCourse.get(course.id());
                if (review != null && course.status() == Status.VALIDATED) {
                    result.add(new RoadmapResponse.DueReview(course.id(), course.title(), review.dueAt(),
                            review.lastScorePercent()));
                }
            }
        }
        result.sort(Comparator.comparing(RoadmapResponse.DueReview::dueAt)); // tri stable : ordre du parcours
        return result;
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
        String roadmapId = roadmapIdOfCourse(courseId);
        Set<String> placementCourses = placementCoursesOf(userId, roadmapId);
        RoadmapCatalog.Structure structure = catalog.structure(roadmapId);
        return new LearnerRoadmap(structure, learnerProgress.learningStatuses(userId), placementCourses);
    }

    /**
     * Cours validés par le dernier positionnement de l'apprenant sur la roadmap du cours : une requête au plus.
     * Sert à vérifier, après une écriture, que le positionnement n'a pas changé entre-temps.
     */
    public Set<String> placementCoursesForCourse(String userId, String courseId) {
        return placementCoursesOf(userId, roadmapIdOfCourse(courseId));
    }

    private String roadmapIdOfCourse(String courseId) {
        return catalog.roadmapIdOfCourse(courseId).orElse(DEFAULT_ROADMAP_ID);
    }

    private Set<String> placementCoursesOf(String userId, String roadmapId) {
        return placements.placementOf(userId, roadmapId)
                .map(LearnerPlacements.Placement::courseIds).orElse(Set.of());
    }

    /**
     * Instantané de la roadmap d'un apprenant (structure, statuts d'apprentissage et cours du positionnement, lus
     * une seule fois) : {@link #current()} = statuts actuels ; {@link #withCourseValidated} = statuts si le cours
     * était validé par examen ; {@link #withPlacementCourses} = même apprentissage avec un autre positionnement
     * (calculs purs, aucune requête).
     */
    public static final class LearnerRoadmap {

        private final RoadmapCatalog.Structure structure;
        private final Map<String, ProgressStatus> learning;
        private final Set<String> placementCourses;
        private final EffectiveProgress effective;
        private final RoadmapResponse current;

        LearnerRoadmap(RoadmapCatalog.Structure structure, Map<String, ProgressStatus> learning,
                       Set<String> placementCourses) {
            this.structure = structure;
            this.learning = Map.copyOf(learning);
            this.placementCourses = Set.copyOf(placementCourses);
            this.effective = effectiveProgress(this.learning, this.placementCourses);
            this.current = build(effective);
        }

        public RoadmapResponse current() {
            return current;
        }

        /** Cours validés par le positionnement lu dans cet instantané. */
        public Set<String> placementCourses() {
            return placementCourses;
        }

        /** Même apprentissage, autre positionnement (vide = sans positionnement). */
        public LearnerRoadmap withPlacementCourses(Set<String> courses) {
            return new LearnerRoadmap(structure, learning, courses);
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
                .map(r -> new RoadmapSummary(r.getId(), r.servedTitle(), r.servedDescription(),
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
        LearnerProgress.Learning learning = learnerProgress.learning(userId);
        EffectiveProgress effective = effectiveProgress(learning.statuses(), placementCourses);
        return withActivity(build(structure.roadmap(), structure.steps(), structure.coursesByStep(),
                effective.progress(), effective.validatedByPlacement()), learning.activity());
    }

    /**
     * Complète la roadmap par la lecture en cours de chaque cours (fonction pure, story #25) : dernière section
     * ouverte et sections lues de chaque cours, et point de reprise {@link RoadmapResponse#resume()} = cours non
     * validé et non verrouillé dont une section a été ouverte le plus récemment (à égalité : ordre du parcours).
     */
    static RoadmapResponse withActivity(RoadmapResponse roadmap, Map<String, CourseActivity> activity) {
        if (activity.isEmpty()) {
            return roadmap;
        }
        List<StepView> steps = new ArrayList<>();
        RoadmapResponse.Resume resume = null;
        Instant resumeAt = null;
        for (StepView step : roadmap.steps()) {
            List<CourseView> courses = new ArrayList<>();
            for (CourseView course : step.courses()) {
                CourseActivity a = activity.get(course.id());
                courses.add(course.withActivity(a));
                if (a != null && a.lastSectionAt() != null && course.status() != Status.VALIDATED
                        && course.status() != Status.LOCKED
                        && (resumeAt == null || a.lastSectionAt().isAfter(resumeAt))) {
                    resumeAt = a.lastSectionAt();
                    resume = new RoadmapResponse.Resume(course.id(), course.title(), step.id(), a.lastSection(),
                            a.sectionsRead(), a.totalSections());
                }
            }
            steps.add(step.withCourses(courses));
        }
        return roadmap.withActivity(steps, resume);
    }

    /** Progression effective : statuts par cours et cours dont la validation vient du positionnement. */
    record EffectiveProgress(Map<String, ProgressStatus> progress, Set<String> validatedByPlacement) {
    }

    /**
     * Combine (fonction pure) la progression d'apprentissage ({@code course_progress}) et les cours validés par
     * le dernier positionnement ({@code placement_results}, un seul document écrit atomiquement) : un cours du
     * positionnement est VALIDATED et marqué « par positionnement » sauf s'il est déjà validé par examen.
     * {@code learning} : statuts d'apprentissage ({@link LearnerProgress#learningStatuses}).
     */
    static EffectiveProgress effectiveProgress(Map<String, ProgressStatus> learning, Set<String> placementCourses) {
        Map<String, ProgressStatus> progress = new HashMap<>(learning);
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
     * Les cours d'une étape verrouillée sont LOCKED (story #54 : même commencés), sauf ceux déjà VALIDATED (acquis,
     * restent consultables pour les révisions).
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
                    .map(c -> new CourseView(c.getId(), c.getOrder(), c.servedTitle(), c.servedSummary(),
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
                    .map(id -> new RequiredStep(id, stepsById.get(id).servedTitle(),
                            statusById.get(id) == Status.VALIDATED))
                    .toList();
            views.add(new StepView(step.getId(), step.getOrder(), step.servedTitle(), step.servedDescription(), status,
                    Progress.of(validated, courses.size()), courseViews, missing, requiredSteps));

            if (status != Status.VALIDATED) {
                List<Prerequisite> blocking = new ArrayList<>(missing);
                courses.stream()
                        .filter(c -> progress.get(c.getId()) != ProgressStatus.VALIDATED)
                        .map(c -> new Prerequisite(step.getId(), step.servedTitle(), c.getId(), c.servedTitle()))
                        .forEach(blocking::add);
                if (courses.isEmpty()) {
                    // Module sans cours : il bloque ses suivants, il doit donc figurer parmi les manquants.
                    blocking.add(Prerequisite.emptyStep(step.getId(), step.servedTitle()));
                }
                blockingById.put(step.getId(), List.copyOf(blocking));
            }

            validatedTotal += validated;
            coursesTotal += courses.size();
        }
        return new RoadmapResponse(roadmap.getId(), roadmap.servedTitle(), roadmap.servedDescription(),
                Progress.of(validatedTotal, coursesTotal), views, null);
    }

    private static Status courseStatus(ProgressStatus progress, Status stepStatus) {
        if (progress == ProgressStatus.VALIDATED) {
            return Status.VALIDATED;
        }
        if (stepStatus == Status.LOCKED) {
            // Story #54 : un module n'est accessible que si tous ses prérequis sont validés, même si l'un de ses
            // cours a déjà été commencé (prérequis ajoutés, positionnement repassé avec un moins bon résultat).
            return Status.LOCKED;
        }
        return progress == ProgressStatus.STARTED ? Status.IN_PROGRESS : Status.AVAILABLE;
    }
}
