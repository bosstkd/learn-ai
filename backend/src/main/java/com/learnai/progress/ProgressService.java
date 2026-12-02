package com.learnai.progress;

import com.learnai.course.CourseService;
import com.learnai.progress.CourseValidation.UnlockedStep;
import com.learnai.roadmap.RoadmapResponse;
import com.learnai.roadmap.RoadmapResponse.StepView;
import com.learnai.roadmap.RoadmapService;
import com.learnai.roadmap.Status;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

/**
 * Écriture de la progression issue de l'apprentissage.
 * <p>
 * Les statuts de la roadmap sont recalculés à chaque lecture à partir de {@code course_progress} : la
 * validation d'un cours débloque donc immédiatement les modules qui en dépendent, sans autre écriture.
 */
@Service
public class ProgressService {

    private final RoadmapService roadmapService;
    private final CourseProgressRepository progressRepository;
    private final MongoTemplate mongo;
    private final Clock clock;

    public ProgressService(RoadmapService roadmapService, CourseProgressRepository progressRepository,
                           MongoTemplate mongo, Clock clock) {
        this.roadmapService = roadmapService;
        this.mongo = mongo;
        this.progressRepository = progressRepository;
        this.clock = clock;
    }

    /**
     * Validation par examen réussi : marque le cours VALIDATED (origine LEARNING, y compris s'il était validé
     * par positionnement) et renvoie les modules débloqués. 2 lectures (progression, positionnement) + 1 écriture
     * atomique : l'état « après » est calculé en mémoire.
     *
     * @throws com.learnai.course.CourseNotFoundException cours inconnu
     * @throws com.learnai.course.CourseLockedException   cours verrouillé : son examen ne peut pas être validé
     */
    public CourseValidation validateByExam(String userId, String courseId) {
        return validateByExam(userId, roadmapService.learnerRoadmapForCourse(userId, courseId), courseId);
    }

    /**
     * Variante sans relecture pour l'appelant qui a déjà chargé la roadmap de l'apprenant (endpoint d'examen :
     * contrôle d'accès, correction puis validation sur le même instantané).
     */
    public CourseValidation validateByExam(String userId, RoadmapService.LearnerRoadmap roadmap, String courseId) {
        RoadmapResponse before = roadmap.current();
        CourseService.AccessibleCourse access = CourseService.requireAccessible(before, courseId);
        markValidated(userId, courseId);
        return diff(before, roadmap.withCourseValidated(courseId), courseId, access.step().id());
    }

    /**
     * L'apprenant commence un cours (à l'ouverture de la page du cours) : un cours AVAILABLE devient STARTED
     * ({@code IN_PROGRESS} sur la roadmap). Idempotent : un cours déjà commencé ou validé (par examen ou par
     * positionnement) n'est pas modifié. Une seule écriture (insertion), sans jamais rétrograder un statut.
     *
     * @throws com.learnai.course.CourseNotFoundException cours inconnu
     * @throws com.learnai.course.CourseLockedException   cours verrouillé
     */
    public CourseStart start(String userId, String courseId) {
        RoadmapResponse roadmap = roadmapService.roadmapForCourse(userId, courseId);
        CourseService.AccessibleCourse access = CourseService.requireAccessible(roadmap, courseId);
        if (access.course().status() != Status.AVAILABLE) {
            return new CourseStart(courseId, access.course().status(), false);
        }
        try {
            progressRepository.insert(new CourseProgress(userId, courseId, ProgressStatus.STARTED, clock.instant()));
        } catch (DuplicateKeyException e) {
            // requête concurrente : le cours vient d'être commencé (ou validé), rien à faire
            return new CourseStart(courseId, Status.IN_PROGRESS, false);
        }
        return new CourseStart(courseId, Status.IN_PROGRESS, true);
    }

    /**
     * Écriture atomique (upsert conditionnel côté serveur, sans lecture préalable du document) : le résultat ne
     * dépend pas d'une écriture concurrente (début du cours, autre validation). Deux upserts simultanés peuvent
     * tenter d'insérer le même couple (index unique) : le perdant refait l'opération, qui devient une mise à jour.
     */
    private void markValidated(String userId, String courseId) {
        try {
            upsertValidated(userId, courseId);
        } catch (DuplicateKeyException e) {
            upsertValidated(userId, courseId);
        }
    }

    private void upsertValidated(String userId, String courseId) {
        Query query = Query.query(Criteria.where("userId").is(userId).and("courseId").is(courseId));
        Update update = new Update()
                .set("status", ProgressStatus.VALIDATED)
                .set("source", ProgressSource.LEARNING)
                .set("updatedAt", clock.instant())
                .unset("statusBeforePlacement");
        mongo.upsert(query, update, CourseProgress.class);
    }

    /** Modules verrouillés avant la validation et accessibles après (fonction pure). */
    static CourseValidation diff(RoadmapResponse before, RoadmapResponse after, String courseId, String stepId) {
        Map<String, Status> previous = before.steps().stream()
                .collect(Collectors.toMap(StepView::id, StepView::status));
        List<UnlockedStep> unlocked = after.steps().stream()
                .filter(s -> previous.get(s.id()) == Status.LOCKED && s.status() != Status.LOCKED)
                .map(s -> new UnlockedStep(s.id(), s.title()))
                .toList();
        boolean stepValidated = after.steps().stream()
                .collect(Collectors.toMap(StepView::id, Function.identity()))
                .get(stepId).status() == Status.VALIDATED;
        return new CourseValidation(courseId, stepId, stepValidated, unlocked);
    }
}
