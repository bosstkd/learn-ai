package com.learnai.exercise;

import com.learnai.i18n.ContentLocale;
import com.learnai.progress.CourseValidation;
import com.learnai.progress.ExercisePass;
import com.learnai.progress.ProgressService;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Story #251 : bouton « Validate » d'un exercice : le code de l'apprenant passe les tests CACHÉS de l'exercice
 * ({@link ExerciseHiddenTestsStore}) dans le service d'exécution isolé, par le harnais {@code validate.py}.
 * <p>
 * Ordre : accès comme l'exercice (404/403), tests cachés (aucun => 409 {@code CODE_VALIDATION_NOT_AVAILABLE}), code
 * (400 comme « Run », AUCUN appel ni décompte), MÊME garde et MÊME quota que « Run » (429), jeton ALÉATOIRE de 256
 * bits propre à cette validation, appel ; RUNNER_BUSY/UNAVAILABLE => 503 sans rien enregistrer. Le résultat n'est
 * lu que dans la ligne signée par le jeton ({@link ValidationReport}) : sans elle, aucun test n'est réussi. Tous les
 * tests réussis => réussite enregistrée UNE fois dans {@code CourseProgress} et cours validé
 * ({@link ProgressService#recordExercisePassed}). La réponse ne contient que libellés et statuts génériques.
 */
@Service
public class ExerciseValidationService {

    public static final String INTERRUPTED = "INTERRUPTED";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final CodeExerciseService exercises;
    private final CodeExerciseCatalog catalog;
    private final ExerciseHiddenTestsStore hiddenTests;
    private final PythonRunService runs;
    private final ProgressService progress;
    private final Duration testTimeout;

    public ExerciseValidationService(CodeExerciseService exercises, CodeExerciseCatalog catalog,
                                     ExerciseHiddenTestsStore hiddenTests,
                                     PythonRunService runs, ProgressService progress,
                                     @Value("${app.python-runner.test-timeout:PT2S}") Duration testTimeout) {
        if (testTimeout == null || testTimeout.isNegative() || testTimeout.isZero()) {
            throw new IllegalArgumentException("app.python-runner.test-timeout must be positive");
        }
        this.exercises = exercises;
        this.catalog = catalog;
        this.hiddenTests = hiddenTests;
        this.runs = runs;
        this.progress = progress;
        this.testTimeout = testTimeout;
    }

    /**
     * État du bouton pour l'exercice d'un cours dont l'accès a déjà été contrôlé par l'appelant (null si le cours n'a
     * pas d'exercice) : 2 lectures + santé du service si l'exercice a des tests cachés.
     */
    public ExerciseValidationStatus statusForCourse(String userId, String courseId) {
        return catalog.find(courseId).map(exercise -> status(userId, exercise)).orElse(null);
    }

    ExerciseValidationStatus status(String userId, CodeExercise exercise) {
        int count = hiddenTests.hiddenTestsOf(exercise).size();
        Instant passedAt = progress.exercisePassedAt(userId, exercise.courseId());
        return new ExerciseValidationStatus(count > 0, count, count > 0 && runs.client().available(), passedAt);
    }

    public ExerciseValidationResult validate(String userId, String exerciseId, String code) {
        CodeExercise exercise = exercises.requireExerciseById(userId, exerciseId);
        List<CodeExercise.HiddenTest> tests = hiddenTests.hiddenTestsOf(exercise);
        if (tests.isEmpty()) {
            throw new ExerciseValidationNotAvailableException();
        }
        PythonRunService.validate(code);
        String token = newToken();
        List<String> testCode = tests.stream().map(CodeExercise.HiddenTest::code).toList();
        // Story #263 : le refus du service est levé DANS la garde, qui rend alors l'exécution au compteur.
        PythonRunOutcome outcome = runs.limited(userId, () -> {
            PythonRunOutcome answer = runs.client().validate(code, testCode, token, (int) testTimeout.toMillis());
            if (PythonRunOutcome.RUNNER_BUSY.equals(answer.status())) {
                throw PythonRunnerUnavailableException.busy();
            }
            if (PythonRunOutcome.RUNNER_UNAVAILABLE.equals(answer.status())) {
                throw PythonRunnerUnavailableException.unavailable();
            }
            return answer;
        });
        Optional<ValidationReport> report = ValidationReport.parse(outcome.stdout(), token, tests.size());
        List<String> statuses = statusesOf(outcome, report, tests.size());
        String status = overall(report, outcome, statuses);
        List<ExerciseValidationResult.TestResult> results = new ArrayList<>();
        int passed = 0;
        for (int i = 0; i < tests.size(); i++) {
            boolean ok = ValidationReport.PASSED.equals(statuses.get(i));
            passed += ok ? 1 : 0;
            results.add(new ExerciseValidationResult.TestResult(i + 1,
                    ContentLocale.text("exercise:" + exercise.courseId() + ".hiddenTests[" + i + "]",
                            tests.get(i).label()), ok, ok ? null : statuses.get(i)));
        }
        ExercisePass pass = null;
        if (passed == tests.size()) {
            pass = progress.recordExercisePassed(userId, exercise.courseId(), exercise.id());
        }
        CourseValidation validation = pass == null ? null : pass.validation();
        Instant passedAt = pass != null ? pass.passedAt() : progress.exercisePassedAt(userId, exercise.courseId());
        return new ExerciseValidationResult(exercise.id(), exercise.courseId(), status, passed, tests.size(),
                List.copyOf(results), pass != null && pass.newlyRecorded(), passedAt, validation != null,
                validation == null ? List.of() : validation.unlockedSteps().stream()
                        .map(s -> new ExerciseValidationResult.UnlockedStep(s.id(), s.title())).toList(),
                runs.timeoutSeconds());
    }

    /**
     * Statut de chaque test (pur) : ceux de la ligne signée ; sans elle, l'issue du conteneur s'applique à TOUS les
     * tests (TIMEOUT, MEMORY_LIMIT) et sinon INTERRUPTED (programme arrêté avant la fin, sortie forgée…).
     */
    static List<String> statusesOf(PythonRunOutcome outcome, Optional<ValidationReport> report, int count) {
        if (report.isPresent()) {
            return report.get().tests();
        }
        String status = switch (outcome.status()) {
            case PythonRunOutcome.TIMEOUT -> "TIMEOUT";
            case PythonRunOutcome.MEMORY_LIMIT -> "MEMORY_LIMIT";
            default -> INTERRUPTED;
        };
        return java.util.Collections.nCopies(count, status);
    }

    /** Statut d'ensemble (pur). */
    static String overall(Optional<ValidationReport> report, PythonRunOutcome outcome, List<String> statuses) {
        if (report.isPresent()) {
            String load = report.get().load();
            return switch (load) {
                case ValidationReport.PASSED -> statuses.stream().allMatch(ValidationReport.PASSED::equals)
                        ? "PASSED" : "FAILED";
                case "SYNTAX_ERROR" -> "SYNTAX_ERROR";
                case "TIMEOUT" -> "TIMEOUT";
                case "MEMORY_LIMIT" -> "MEMORY_LIMIT";
                default -> "LOAD_ERROR";
            };
        }
        return switch (outcome.status()) {
            case PythonRunOutcome.TIMEOUT -> "TIMEOUT";
            case PythonRunOutcome.MEMORY_LIMIT -> "MEMORY_LIMIT";
            default -> INTERRUPTED;
        };
    }

    static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
