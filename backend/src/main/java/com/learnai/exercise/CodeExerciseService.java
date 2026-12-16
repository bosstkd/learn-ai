package com.learnai.exercise;

import com.learnai.course.CourseReadingService;
import com.learnai.course.CourseService;
import com.learnai.error.ErrorCode;
import com.learnai.error.FieldErrors;
import com.learnai.i18n.ContentLocale;
import com.learnai.roadmap.RoadmapService;
import com.learnai.roadmap.Status;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Exercice de code noté d'un examen (story #61). Accès comme l'examen : 404 cours inconnu, 403 cours verrouillé,
 * 403 tant qu'une section n'est pas lue (sauf cours validé), 404 {@code CODE_EXERCISE_NOT_FOUND} si le cours n'a pas
 * d'exercice. Exécution dans le bac à sable ({@link CodeRunner}, délai {@code app.code-sandbox.timeout} <= 10 s) :
 * une seule à la fois par apprenant (429), au plus {@code app.code-sandbox.max-concurrent} par backend (503 BUSY).
 * Chaque exécution met à jour {@link CodeExerciseResult} (meilleur et dernier score, dernier code). Le score est
 * montré à l'apprenant ; il ne change pas la validation du cours, qui reste celle de l'examen.
 */
@Service
public class CodeExerciseService {

    /** Délai maximal d'une exécution (critère de la story). */
    public static final Duration MAX_TIMEOUT = Duration.ofSeconds(10);

    private final CodeExerciseCatalog catalog;
    private volatile CodeRunner runner;
    private final CodeExerciseResultRepository results;
    private final RoadmapService roadmapService;
    private final CourseReadingService readings;
    private final Clock clock;
    private final Duration timeout;
    private final Semaphore slots;
    private final Set<String> running = ConcurrentHashMap.newKeySet();

    public CodeExerciseService(CodeExerciseCatalog catalog, CodeRunner runner, CodeExerciseResultRepository results,
                               RoadmapService roadmapService, CourseReadingService readings, Clock clock,
                               @Value("${app.code-sandbox.timeout:PT10S}") Duration timeout,
                               @Value("${app.code-sandbox.max-concurrent:4}") int maxConcurrent) {
        if (timeout == null || timeout.isNegative() || timeout.isZero() || timeout.compareTo(MAX_TIMEOUT) > 0) {
            throw new IllegalArgumentException("app.code-sandbox.timeout must be between 1 and 10 seconds");
        }
        if (maxConcurrent < 1) {
            throw new IllegalArgumentException("app.code-sandbox.max-concurrent must be at least 1");
        }
        this.catalog = catalog;
        this.runner = runner;
        this.results = results;
        this.roadmapService = roadmapService;
        this.readings = readings;
        this.clock = clock;
        this.timeout = timeout;
        this.slots = new Semaphore(maxConcurrent);
    }

    public CodeExerciseView exercise(String userId, String courseId) {
        CodeExercise exercise = requireExercise(userId, courseId);
        CodeExerciseResult previous = previous(userId, courseId, exercise);
        return new CodeExerciseView(courseId, exercise.id(),
                ContentLocale.text("exercise:" + courseId + ".title", exercise.title()),
                ContentLocale.text("exercise:" + courseId + ".prompt", exercise.prompt()),
                exercise.starterCode(), exercise.tests().stream().map(CodeExercise.Test::name).toList(),
                (int) timeout.toSeconds(), CodeExercise.MAX_CODE_LENGTH, runner.available(),
                previous == null ? null : new CodeExerciseView.Score(previous.bestPassed(), previous.bestTotal(),
                        previous.bestAt()),
                previous == null ? null : new CodeExerciseView.Score(previous.lastPassed(), previous.lastTotal(),
                        previous.lastAt()),
                previous == null ? null : previous.lastCode(), previous == null ? 0 : previous.runs());
    }

    public CodeRunResult run(String userId, String courseId, String code) {
        CodeExercise exercise = requireExercise(userId, courseId);
        validate(code);
        if (!running.add(CodeExerciseResult.key(userId, courseId))) {
            throw new CodeRunInProgressException();
        }
        try {
            if (!slots.tryAcquire()) {
                throw CodeSandboxUnavailableException.busy();
            }
            CodeRunner.RunReport report;
            try {
                report = runner.run(code, exercise.tests(), timeout);
            } finally {
                slots.release();
            }
            CodeExerciseResult saved = results.save(CodeExerciseResult.next(previous(userId, courseId, exercise),
                    userId, courseId, exercise.id(), report.passed(), report.total(), code, clock.instant()));
            String outcomeCode = runCode(report);
            return new CodeRunResult(report.status(), report.passed(), report.total(),
                    report.total() > 0 && report.passed() == report.total(), report.tests(), report.error(),
                    report.output(), report.outputTruncated(), report.durationMs(), (int) timeout.toSeconds(),
                    new CodeExerciseView.Score(saved.bestPassed(), saved.bestTotal(), saved.bestAt()), outcomeCode,
                    ErrorCode.CODE_RUN_TIMEOUT.name().equals(outcomeCode)
                            ? Map.of("seconds", (int) timeout.toSeconds()) : Map.of(), report.engine());
        } finally {
            running.remove(CodeExerciseResult.key(userId, courseId));
        }
    }

    /**
     * Story #254 : code d'issue montré à l'apprenant (pur) : celui du moteur, sinon déduit du statut (TIMEOUT) ou de
     * la sortie tronquée ; null si l'exécution s'est déroulée normalement.
     */
    static String runCode(CodeRunner.RunReport report) {
        if (report.code() != null) {
            return report.code();
        }
        if (report.status() == CodeRunner.Status.TIMEOUT) {
            return ErrorCode.CODE_RUN_TIMEOUT.name();
        }
        return report.outputTruncated() ? ErrorCode.CODE_RUN_OUTPUT_TRUNCATED.name() : null;
    }

    /** 400 si le code est vide ou trop long. Pur. */
    static void validate(String code) {
        if (code == null || code.isBlank()) {
            throw new InvalidCodeSubmissionException(FieldErrors.of("code", ErrorCode.CODE_EXERCISE_CODE_REQUIRED));
        }
        if (code.length() > CodeExercise.MAX_CODE_LENGTH) {
            throw new InvalidCodeSubmissionException(FieldErrors.of("code", ErrorCode.CODE_EXERCISE_CODE_TOO_LONG,
                    Map.of("max", CodeExercise.MAX_CODE_LENGTH)));
        }
    }

    /** Résultats précédents pour CET exercice (un exercice remplacé repart de zéro). */
    private CodeExerciseResult previous(String userId, String courseId, CodeExercise exercise) {
        return results.findById(CodeExerciseResult.key(userId, courseId))
                .filter(r -> exercise.id().equals(r.exerciseId())).orElse(null);
    }

    /**
     * Story #250 : exercice d'après son identifiant, avec les MÊMES contrôles d'accès que l'exercice de l'examen
     * (404 inconnu, 403 cours verrouillé ou sections non lues).
     */
    CodeExercise requireExerciseById(String userId, String exerciseId) {
        CodeExercise exercise = catalog.findById(exerciseId).orElseThrow(CodeExerciseNotFoundException::new);
        return requireExercise(userId, exercise.courseId());
    }

    private CodeExercise requireExercise(String userId, String courseId) {
        RoadmapService.LearnerRoadmap roadmap = roadmapService.learnerRoadmapForCourse(userId, courseId);
        CourseService.AccessibleCourse access = CourseService.requireAccessible(roadmap.current(), courseId);
        CodeExercise exercise = catalog.find(courseId).orElseThrow(CodeExerciseNotFoundException::new);
        if (access.course().status() != Status.VALIDATED) {
            readings.requireAllRead(userId, courseId);
        }
        return exercise;
    }

    /** Remplace le bac à sable (tests : faux bac à sable sans nouveau contexte Spring) ; renvoie le précédent. */
    CodeRunner useRunner(CodeRunner newRunner) {
        CodeRunner previous = runner;
        runner = newRunner;
        return previous;
    }
}
