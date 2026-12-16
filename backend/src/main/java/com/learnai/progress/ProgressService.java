package com.learnai.progress;

import com.learnai.activity.LearningActivity;
import com.learnai.activity.ActivityKind;
import com.learnai.roadmap.ProgressStatus;

import com.learnai.course.CourseLockedException;
import com.learnai.course.CourseReadingProgress;
import com.learnai.course.CourseReadingService;
import com.learnai.course.CourseService;
import com.learnai.course.ReadingAnchor;
import com.learnai.progress.CourseValidation.UnlockedStep;
import com.learnai.roadmap.RoadmapResponse;
import com.learnai.roadmap.RoadmapResponse.StepView;
import com.learnai.roadmap.RoadmapService;
import com.learnai.roadmap.Status;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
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
    private final CourseReadingService readingService;

    private final LearningActivity activity;

    /** Story #161 : temps de lecture crédité (absent = pas de temps minimal, tests unitaires). */
    private com.learnai.activity.StudyTime studyTime;
    private int skimWordsPerMinute = ReadingCompletion.DEFAULT_SKIM_WORDS_PER_MINUTE;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setStudyTime(com.learnai.activity.StudyTime studyTime) {
        this.studyTime = studyTime;
    }

    @org.springframework.beans.factory.annotation.Autowired
    void setSkimWordsPerMinute(
            @org.springframework.beans.factory.annotation.Value("${app.reading.completion-skim-words-per-minute:600}")
            int wordsPerMinute) {
        this.skimWordsPerMinute = wordsPerMinute;
    }

    /** Tests : vitesse de survol (0 = pas de temps minimal) ; renvoie la précédente. */
    int useSkimWordsPerMinute(int wordsPerMinute) {
        int previous = skimWordsPerMinute;
        skimWordsPerMinute = wordsPerMinute;
        return previous;
    }

    public ProgressService(RoadmapService roadmapService, CourseProgressRepository progressRepository,
                           MongoTemplate mongo, Clock clock, CourseReadingService readingService,
                           LearningActivity activity) {
        this.activity = activity;
        this.roadmapService = roadmapService;
        this.readingService = readingService;
        this.mongo = mongo;
        this.progressRepository = progressRepository;
        this.clock = clock;
    }

    /**
     * Validation par examen réussi : marque le cours VALIDATED (y compris s'il était validé par
     * positionnement : la validation par examen l'emporte) et renvoie les modules débloqués. 2 lectures (progression, positionnement) + 1 écriture
     * atomique (+ 1 relecture du positionnement si l'accès au cours en dépend) : l'état « après » est calculé en
     * mémoire.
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
     * <p>
     * Course avec un nouveau positionnement (pas de transaction MongoDB) : si l'accès au cours dépend de cours
     * validés par positionnement, le positionnement est relu APRÈS l'écriture (1 requête). S'il a changé et que le
     * cours est désormais verrouillé, la validation est annulée (écriture conditionnelle qui rétablit le document
     * précédent) et {@link CourseLockedException} est levée : la validation n'est conservée que si elle précède
     * le nouveau positionnement.
     * <p>
     * Positionnement enregistré APRÈS la relecture : la validation est gardée, et ce n'est pas une incohérence.
     * L'écriture de la validation précède alors celle du positionnement : l'état final et la réponse de l'examen
     * sont exactement ceux de l'ordre séquentiel « examen réussi, puis questionnaire repassé » (qui garde aussi la
     * validation : un nouveau positionnement ne retire jamais un cours validé par examen). Seule la réponse du
     * questionnaire, calculée sur une lecture antérieure de la progression, peut ne pas encore montrer ce cours
     * validé (la roadmap rechargée le montre). Le seul ordre impossible à reproduire séquentiellement (positionnement écrit AVANT
     * la validation, cours déjà verrouillé) est précisément celui que la relecture détecte et annule. Vérifié sur
     * un vrai MongoDB par {@code ExamPlacementRaceRealMongoIntegrationTest}.
     */
    public CourseValidation validateByExam(String userId, RoadmapService.LearnerRoadmap roadmap, String courseId) {
        RoadmapResponse before = roadmap.current();
        CourseService.AccessibleCourse access = CourseService.requireAccessible(before, courseId);
        boolean dependsOnPlacement = !roadmap.placementCourses().isEmpty()
                && !isAccessible(roadmap.withPlacementCourses(Set.of()).current(), courseId);
        Instant at = clock.instant().truncatedTo(ChronoUnit.MILLIS); // précision des dates BSON
        CourseProgress previous = markValidated(userId, courseId, at);
        RoadmapService.LearnerRoadmap snapshot = roadmap;
        if (dependsOnPlacement) {
            Set<String> placementNow = roadmapService.placementCoursesForCourse(userId, courseId);
            if (!placementNow.equals(roadmap.placementCourses())) {
                snapshot = roadmap.withPlacementCourses(placementNow);
                try {
                    access = CourseService.requireAccessible(snapshot.current(), courseId);
                } catch (CourseLockedException e) {
                    revertValidation(userId, courseId, at, previous);
                    throw e;
                }
            }
        }
        return diff(snapshot.current(), snapshot.withCourseValidated(courseId), courseId, access.step().id());
    }

    private static boolean isAccessible(RoadmapResponse roadmap, String courseId) {
        try {
            CourseService.requireAccessible(roadmap, courseId);
            return true;
        } catch (CourseLockedException e) {
            return false;
        }
    }

    /**
     * Story #251 : réussite de l'exercice de code (TOUS ses tests cachés passés, constatée par le serveur) : écrite UNE
     * seule fois dans {@link CourseProgress} ({@code exercisePassedAt}, {@code exercisePassedId} : upsert conditionné
     * par l'absence de {@code exercisePassedAt} ; une seconde validation, même simultanée, ne réécrit rien), puis le
     * cours est VALIDÉ par la logique de l'examen ({@link #validateByExam}) s'il ne l'était pas : tableau de bord,
     * roadmap et déblocage des modules suivent. Seul le serveur appelle cette méthode (aucune route ne l'expose).
     * L'appelant a vérifié l'accès au cours.
     */
    public ExercisePass recordExercisePassed(String userId, String courseId, String exerciseId) {
        Instant at = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        Query notYet = Query.query(Criteria.where("userId").is(userId).and("courseId").is(courseId)
                .and("exercisePassedAt").exists(false));
        Update update = new Update().set("exercisePassedAt", at).set("exercisePassedId", exerciseId)
                .setOnInsert("status", ProgressStatus.STARTED).setOnInsert("updatedAt", at);
        CourseProgress written;
        try {
            written = mongo.findAndModify(notYet, update,
                    FindAndModifyOptions.options().upsert(true).returnNew(true), CourseProgress.class);
        } catch (DuplicateKeyException e) {
            written = null; // déjà enregistrée (le document existe avec exercisePassedAt)
        }
        if (written == null || !at.equals(written.getExercisePassedAt())) {
            CourseProgress current = progressRepository.findByUserIdAndCourseId(userId, courseId).orElse(null);
            return new ExercisePass(courseId, exerciseId, false,
                    current == null ? null : current.getExercisePassedAt(), null);
        }
        CourseValidation validation = written.getStatus() == ProgressStatus.VALIDATED
                ? null : validateByExam(userId, courseId);
        return new ExercisePass(courseId, exerciseId, true, at, validation);
    }

    /** Story #251 : date de la réussite de l'exercice du cours (null si pas encore réussi). 1 lecture. */
    public Instant exercisePassedAt(String userId, String courseId) {
        return progressRepository.findByUserIdAndCourseId(userId, courseId)
                .map(CourseProgress::getExercisePassedAt).orElse(null);
    }

    /**
     * Annule la validation écrite à {@code at} : rétablit le document précédent (supprimé s'il n'existait pas),
     * seulement s'il n'a pas été réécrit depuis (condition sur {@code updatedAt}).
     */
    private void revertValidation(String userId, String courseId, Instant at, CourseProgress previous) {
        Query ours = Query.query(Criteria.where("userId").is(userId).and("courseId").is(courseId)
                .and("status").is(ProgressStatus.VALIDATED).and("updatedAt").is(at));
        if (previous == null) {
            mongo.remove(ours, CourseProgress.class);
            return;
        }
        Update restore = new Update()
                .set("status", previous.getStatus())
                .set("updatedAt", previous.getUpdatedAt());
        mongo.updateFirst(ours, restore, CourseProgress.class);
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
     * L'apprenant ouvre la section {@code section} du cours (story #25) : la section est marquée lue
     * ({@code course_section_reads}, seule liste des sections lues) puis enregistrée comme
     * dernière section ouverte dans {@code course_progress} (le cours devient STARTED s'il n'avait pas de
     * progression : ouvrir une section, c'est commencer le cours). 2 lectures (progression, positionnement) +
     * 1 lecture du contenu + 2 écritures atomiques et idempotentes (un rejeu donne le même état) ;
     * aucune copie des sections lues n'est écrite dans {@code course_progress} (story #94) et {@code updatedAt}
     * (date du statut) n'est pas modifié. Une ouverture plus ancienne reçue en retard l'emporte sur la plus récente : sans effet pratique
     * (un seul onglet actif) et corrigé à la section suivante.
     *
     * @throws com.learnai.course.CourseNotFoundException  cours inconnu
     * @throws CourseLockedException                       cours verrouillé
     * @throws com.learnai.course.SectionNotFoundException le cours n'a pas cette section
     */
    public CourseResume recordSection(String userId, String courseId, int section) {
        return recordSection(userId, courseId, section, null);
    }

    /**
     * Comme {@link #recordSection(String, String, int)}, avec le défilement dans la section (story #110 :
     * {@code scroll} 0..100, null = haut de la section, alors effacé).
     */
    public CourseResume recordSection(String userId, String courseId, int section, Integer scroll) {
        return recordSection(userId, courseId, section, scroll, null);
    }

    /**
     * Comme {@link #recordSection(String, String, int, Integer)}, avec l'ancre de lecture (story #112 : bloc en haut
     * de la fenêtre ; null = effacée).
     */
    public CourseResume recordSection(String userId, String courseId, int section, Integer scroll,
                                      ReadingAnchor anchor) {
        return recordSection(userId, courseId, section, scroll, anchor, null);
    }

    /** Comme ci-dessus, depuis l'onglet {@code viewId} (story #126 : rappel « livre fermé »). */
    public CourseResume recordSection(String userId, String courseId, int section, Integer scroll,
                                      ReadingAnchor anchor, String viewId) {
        return recordSection(userId, courseId, section, scroll, anchor, viewId, false);
    }

    /**
     * Comme ci-dessus ; story #156 : {@code reachedEnd} = la fin de la section a été vue à l'écran. La section
     * n'est TERMINÉE (série) que la première fois que sa fin est vue ; un simple affichage = {@code SECTION_READ}.
     */
    public CourseResume recordSection(String userId, String courseId, int section, Integer scroll,
                                      ReadingAnchor anchor, String viewId, boolean reachedEnd) {
        RoadmapResponse roadmap = roadmapService.roadmapForCourse(userId, courseId);
        Status status = CourseService.requireAccessible(roadmap, courseId).course().status();
        // story #161 : fin vue + temps de lecture actif suffisant (sinon simple lecture, temps manquant renvoyé)
        CourseReadingProgress reading = readingService.markReadOfAccessibleCourse(userId, courseId, section, viewId,
                reachedEnd, s -> missingReadingSeconds(userId, courseId, s.order(), s.wordCount()));
        CourseProgress previous;
        try {
            previous = upsertLastSection(userId, courseId, section, scroll, anchor);
        } catch (DuplicateKeyException e) {
            previous = upsertLastSection(userId, courseId, section, scroll, anchor); // insertion concurrente
        }
        // story #29 : jour d'apprentissage ; story #156 : fin de la section vue pour la PREMIÈRE fois = section
        // TERMINÉE (compte pour la série), simple affichage = SECTION_READ (ne compte pas)
        activity.record(userId, reading.newlyCompleted() ? ActivityKind.SECTION_COMPLETED
                : ActivityKind.SECTION_READ);
        boolean started = previous == null && status == Status.AVAILABLE;
        return new CourseResume(courseId, started ? Status.IN_PROGRESS : status, started, section,
                reading.readSections(), reading.totalSections(), reading.allSectionsRead(), scroll, anchor,
                reading.sectionCompleted(), reading.completionWaitSeconds() > 0 ? reading.completionWaitSeconds()
                : null);
    }

    private int missingReadingSeconds(String userId, String courseId, int section, int wordCount) {
        int required = ReadingCompletion.requiredSeconds(wordCount, skimWordsPerMinute);
        if (required == 0 || studyTime == null) {
            return 0;
        }
        return ReadingCompletion.missingSeconds(required, studyTime.readingSeconds(userId, courseId, section));
    }

    private CourseProgress upsertLastSection(String userId, String courseId, int section, Integer scroll,
                                             ReadingAnchor anchor) {
        Instant now = clock.instant();
        Query query = Query.query(Criteria.where("userId").is(userId).and("courseId").is(courseId));
        Update update = new Update()
                .setOnInsert("status", ProgressStatus.STARTED)
                .setOnInsert("updatedAt", now)
                .set("lastSection", section)
                .set("lastSectionAt", now)
                .unset("sectionsRead") // ancienne copie (story #94) : la seule liste est course_section_reads
                .unset("totalSections");
        if (scroll == null) {
            update.unset("lastSectionScroll");
        } else {
            update.set("lastSectionScroll", scroll);
        }
        if (anchor == null) {
            update.unset("lastSectionBlock").unset("lastSectionBlockKey").unset("lastSectionBlockOffset");
        } else {
            update.set("lastSectionBlock", anchor.block()).set("lastSectionBlockOffset", anchor.offset());
            if (anchor.key() == null) {
                update.unset("lastSectionBlockKey");
            } else {
                update.set("lastSectionBlockKey", anchor.key());
            }
        }
        return mongo.findAndModify(query, update, FindAndModifyOptions.options().upsert(true).returnNew(false),
                CourseProgress.class);
    }

    /**
     * Écriture atomique (upsert conditionnel côté serveur, sans lecture préalable du document) : le résultat ne
     * dépend pas d'une écriture concurrente (début du cours, autre validation). Deux upserts simultanés peuvent
     * tenter d'insérer le même couple (index unique) : le perdant refait l'opération, qui devient une mise à jour.
     *
     * @return document avant l'écriture ({@code null} s'il n'existait pas), pour une éventuelle annulation
     */
    private CourseProgress markValidated(String userId, String courseId, Instant at) {
        try {
            return upsertValidated(userId, courseId, at);
        } catch (DuplicateKeyException e) {
            return upsertValidated(userId, courseId, at);
        }
    }

    private CourseProgress upsertValidated(String userId, String courseId, Instant at) {
        Query query = Query.query(Criteria.where("userId").is(userId).and("courseId").is(courseId));
        Update update = new Update()
                .set("status", ProgressStatus.VALIDATED)
                .set("updatedAt", at);
        return mongo.findAndModify(query, update, FindAndModifyOptions.options().upsert(true).returnNew(false),
                CourseProgress.class);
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
