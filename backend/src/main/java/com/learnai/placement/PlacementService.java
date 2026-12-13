package com.learnai.placement;

import com.learnai.placement.PlacementResponse.GoalView;
import com.learnai.placement.PlacementResponse.LevelView;
import com.learnai.placement.PlacementResult.CourseRef;
import com.learnai.placement.PlacementResult.StartingPoint;
import com.learnai.progress.CourseProgress;
import com.learnai.progress.CourseProgressRepository;
import com.learnai.roadmap.ProgressStatus;
import com.learnai.roadmap.Course;
import com.learnai.roadmap.CourseRepository;
import com.learnai.roadmap.RoadmapResponse;
import com.learnai.roadmap.RoadmapResponse.CourseView;
import com.learnai.roadmap.RoadmapResponse.StepView;
import com.learnai.roadmap.RoadmapService;
import com.learnai.roadmap.Status;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.repository.CrudRepository;
import org.springframework.stereotype.Service;

/**
 * Passage du questionnaire de positionnement : calcule le niveau de départ et mémorise le résultat, qui porte
 * la liste des cours « validés par positionnement ». Ces validations ne sont pas écrites dans
 * {@code course_progress} : la roadmap les déduit du résultat ({@link RoadmapService#roadmapFor(String, String)}).
 * Un passage = une seule écriture de document, donc atomique sans transaction MongoDB : refaire le
 * questionnaire remplace d'un coup les validations précédentes (les cours validés par examen ne sont jamais
 * touchés).
 */
@Service
public class PlacementService {

    private static final Logger LOG = LoggerFactory.getLogger(PlacementService.class);

    private final PlacementQuestionnaires questionnaires;
    private final PlacementQuestionnaireRegistry versions;
    private final PlacementResultRepository resultRepository;
    private final PlacementSkipRepository skipRepository;
    private final CourseProgressRepository progressRepository;
    private final CourseRepository courseRepository;
    private final RoadmapService roadmapService;
    private final Clock clock;

    public PlacementService(PlacementQuestionnaires questionnaires, PlacementQuestionnaireRegistry versions,
                            PlacementResultRepository resultRepository,
                            PlacementSkipRepository skipRepository, CourseProgressRepository progressRepository, CourseRepository courseRepository,
                            RoadmapService roadmapService, Clock clock) {
        this.questionnaires = questionnaires;
        this.versions = versions;
        this.resultRepository = resultRepository;
        this.skipRepository = skipRepository;
        this.progressRepository = progressRepository;
        this.courseRepository = courseRepository;
        this.roadmapService = roadmapService;
        this.clock = clock;
    }

    /**
     * Questionnaire de la roadmap {@code roadmapId} ({@code null} = roadmap par défaut).
     *
     * @throws PlacementQuestionnaireNotFoundException roadmap sans questionnaire (404)
     */
    public QuestionnaireResponse questionnaire(String roadmapId) {
        return QuestionnaireResponse.of(questionnaires.require(roadmapId).definition(),
                questionnaires.french(roadmapId));
    }

    /** Dernier résultat sur cette roadmap ; 404 (questionnaire ou résultat absent). */
    public PlacementResponse resultFor(String userId, String roadmapId) {
        PlacementQuestionnaire questionnaire = questionnaires.require(roadmapId);
        return toResponse(resultRepository.findById(PlacementResult.key(userId, questionnaire.roadmapId()))
                .orElseThrow(PlacementNotFoundException::new), questionnaire);
    }

    /**
     * Positionnements de l'apprenant sur toutes les roadmaps qui ont un questionnaire (roadmap par défaut
     * d'abord, puis par titre) : 3 lectures (roadmaps, résultats, choix d'ignorer), quel que soit leur nombre.
     */
    public List<RoadmapPlacementView> overview(String userId) {
        List<RoadmapService.RoadmapSummary> roadmaps = roadmapService.roadmaps().stream()
                .filter(r -> questionnaires.find(r.id()).isPresent())
                .sorted(java.util.Comparator.comparing((RoadmapService.RoadmapSummary r) -> !r.defaultRoadmap())
                        .thenComparing(RoadmapService.RoadmapSummary::title))
                .toList();
        List<String> keys = roadmaps.stream().map(r -> PlacementResult.key(userId, r.id())).toList();
        Map<String, PlacementResult> results = new java.util.HashMap<>();
        resultRepository.findAllById(keys).forEach(r -> results.put(r.key(), r));
        Map<String, Instant> skipped = new java.util.HashMap<>();
        skipRepository.findAllById(keys).forEach(s -> skipped.put(s.key(), s.skippedAt()));
        return roadmaps.stream().map(r -> {
            String key = PlacementResult.key(userId, r.id());
            PlacementResult result = results.get(key);
            return new RoadmapPlacementView(r.id(), r.title(), r.defaultRoadmap(),
                    result == null ? null : toResponse(result, questionnaires.require(r.id())), skipped.get(key));
        }).toList();
    }

    /**
     * Évalue les réponses au questionnaire de la roadmap {@code roadmapId} : seuls les cours de cette roadmap
     * peuvent être validés ; le résultat remplace le précédent de cette roadmap (les autres ne changent pas).
     */
    public PlacementResponse submit(String userId, String roadmapId, Map<String, String> answers) {
        PlacementQuestionnaire questionnaire = questionnaires.require(roadmapId);
        PlacementDefinition definition = questionnaire.definition();
        // Story #30 : un cours non publié est invisible des apprenants, le positionnement ne le valide pas ;
        // story #153 : ni un cours d'un module retiré (cours SERVIS seulement).
        Set<String> served = roadmapService.servedCourseIds(questionnaire.roadmapId());
        List<Course> courses = courseRepository.findByRoadmapIdOrderByOrderAsc(questionnaire.roadmapId()).stream()
                .filter(c -> served.contains(c.getId())).toList();
        Map<String, List<String>> coursesByStep = courses.stream().collect(Collectors.groupingBy(
                Course::getStepId, LinkedHashMap::new, Collectors.mapping(Course::getId, Collectors.toList())));
        // Validation des réponses avant toute écriture.
        PlacementAssessment assessment = PlacementRules.evaluate(definition, answers, coursesByStep);
        Instant now = clock.instant();

        // Cours maîtrisés, hors cours déjà validés par examen (ceux-là restent « validés par l'apprentissage »).
        Set<String> validatedByExam = progressRepository.findByUserId(userId).stream()
                .filter(p -> p.getStatus() == ProgressStatus.VALIDATED)
                .map(CourseProgress::getCourseId)
                .collect(Collectors.toSet());
        Map<String, Course> courseById = courses.stream().collect(Collectors.toMap(Course::getId, Function.identity()));
        List<CourseRef> validated = assessment.coursesToValidate().stream()
                .filter(courseId -> !validatedByExam.contains(courseId))
                .map(courseId -> new CourseRef(courseId, courseById.get(courseId).servedTitle()))
                .toList();
        Set<String> validatedIds = validated.stream().map(CourseRef::id).collect(Collectors.toSet());

        String roadmap = questionnaire.roadmapId();
        PlacementResult result = new PlacementResult(PlacementResult.key(userId, roadmap), definition.id(),
                questionnaire.version(), Map.copyOf(answers), assessment.goal().id(), assessment.level().id(),
                assessment.level().title(), assessment.domains(), validated,
                startingPoint(roadmapService.roadmapFor(userId, roadmap, validatedIds)), now, roadmap);
        // Unique écriture, atomique sans transaction : elle remplace le résultat précédent, donc à la fois les
        // anciennes validations par positionnement et les nouvelles (elles sont déduites de ce document).
        saveConcurrently(resultRepository, result);
        return toResponse(result, questionnaire);
    }

    /**
     * Mémorise le choix d'ignorer le questionnaire : une seule écriture (idempotente), aucune validation ni
     * modification de la progression ou d'un résultat déjà passé.
     */
    public PlacementSkipResponse skip(String userId, String roadmapId) {
        PlacementQuestionnaire questionnaire = questionnaires.require(roadmapId);
        PlacementSkip skip = saveConcurrently(skipRepository,
                new PlacementSkip(PlacementResult.key(userId, questionnaire.roadmapId()), clock.instant()));
        return new PlacementSkipResponse(skip.skippedAt());
    }

    /**
     * Remplacement (upsert sur {@code _id} = apprenant|roadmap) tolérant aux envois simultanés du même apprenant :
     * deux upserts concurrents d'un document encore absent peuvent se heurter sur l'index {@code _id}
     * ({@link DuplicateKeyException}) ; le document existe alors, le second remplacement réussit (le dernier
     * envoi l'emporte, chaque document étant complet et cohérent).
     */
    static <T> T saveConcurrently(CrudRepository<T, String> repository, T document) {
        try {
            return repository.save(document);
        } catch (DuplicateKeyException e) {
            return repository.save(document);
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

    /**
     * Les titres (niveau, objectif) viennent de la version du questionnaire passée par l'apprenant, conservée
     * en base : tout résultat a une version (les résultats antérieurs au versionnement en ont reçu une par
     * {@link PlacementResultVersionMigration}). Version absente ou introuvable = base incohérente (version
     * supprimée de {@code placement_questionnaires}, sauvegarde partielle) : avertissement, puis affichage avec
     * le questionnaire courant et les valeurs stockées plutôt qu'une erreur.
     */
    private PlacementResponse toResponse(PlacementResult r, PlacementQuestionnaire questionnaire) {
        PlacementDefinition d = versions.definition(r.questionnaireVersion()).orElseGet(() -> {
            LOG.warn("Placement result {} references an unknown questionnaire version {}: displayed with the "
                    + "current questionnaire.", r.key(), r.questionnaireVersion());
            return questionnaire.definition();
        });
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
