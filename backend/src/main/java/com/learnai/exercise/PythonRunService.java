package com.learnai.exercise;

import com.learnai.error.ErrorCode;
import com.learnai.error.FieldErrors;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Story #250 : bouton « Run » d'un exercice : le code de l'apprenant est exécuté TEL QUEL par le service d'exécution
 * Python isolé (runner-service, story #248) et la sortie lui est rendue (rien n'est noté ni enregistré). Ordre :
 * accès comme l'exercice de l'examen (404/403), code (400 vide, > {@link #MAX_CODE_BYTES} octets UTF-8, octet nul :
 * AUCUN appel au service ni décompte), une exécution à la fois par apprenant (429 RUN_IN_PROGRESS), limite par
 * apprenant ({@link CodeRunRateLimiter}, 429), puis appel ; RUNNER_BUSY/RUNNER_UNAVAILABLE => 503.
 */
@Service
public class PythonRunService {

    /** 20 Ko (critère de la story) : <= 20 000 caractères, la limite du service d'exécution. */
    public static final int MAX_CODE_BYTES = 20_000;
    /** Garde-fou : une sortie plus longue (service non conforme) est tronquée ici aussi (64 Ko comme le service). */
    public static final int MAX_OUTPUT_CHARS = 64 * 1024;

    private final CodeExerciseService exercises;
    private final CodeRunRateLimiter limiter;
    private volatile PythonRunClient client;
    private final int timeoutSeconds;
    private final Set<String> running = ConcurrentHashMap.newKeySet();

    public PythonRunService(CodeExerciseService exercises, CodeRunRateLimiter limiter, PythonRunClient client,
                            @Value("${app.python-runner.timeout-seconds:10}") int timeoutSeconds) {
        this.exercises = exercises;
        this.limiter = limiter;
        this.client = client;
        this.timeoutSeconds = timeoutSeconds;
    }

    public PythonRunResult run(String userId, String exerciseId, String code) {
        CodeExercise exercise = exercises.requireExerciseById(userId, exerciseId);
        validate(code);
        return limited(userId, () -> resultOf(exercise.id(), client.run(code), timeoutSeconds));
    }

    /**
     * Story #251 : MÊME garde que « Run » pour la validation : une exécution à la fois par apprenant (429
     * RUN_IN_PROGRESS), puis même compteur de quota (429 CODE_RUN_RATE_LIMITED), puis l'action. Story #263 : une
     * action refusée par le service ({@link PythonRunnerUnavailableException} : occupé ou indisponible, rien exécuté)
     * rend l'exécution au compteur.
     */
    <T> T limited(String userId, java.util.function.Supplier<T> action) {
        if (!running.add(userId)) {
            throw new CodeRunInProgressException();
        }
        try {
            java.time.Instant window = limiter.acquire(userId);
            try {
                return action.get();
            } catch (PythonRunnerUnavailableException refused) {
                limiter.release(userId, window);
                throw refused;
            }
        } finally {
            running.remove(userId);
        }
    }

    /** Exécutions comptées pour cet apprenant dans la fenêtre en cours (tests). */
    int limiterCount(String userId) {
        return limiter.countOf(userId);
    }

    /** Client du service d'exécution (partagé avec la validation, story #251). */
    PythonRunClient client() {
        return client;
    }

    int timeoutSeconds() {
        return timeoutSeconds;
    }

    /** 400 si le code est vide, dépasse 20 Ko (UTF-8) ou contient un octet nul. Pur. */
    static void validate(String code) {
        if (code == null || code.isBlank()) {
            throw new InvalidCodeSubmissionException(FieldErrors.of("code", ErrorCode.CODE_EXERCISE_CODE_REQUIRED));
        }
        if (code.getBytes(StandardCharsets.UTF_8).length > MAX_CODE_BYTES) {
            throw new InvalidCodeSubmissionException(FieldErrors.of("code", ErrorCode.CODE_RUN_CODE_TOO_LARGE,
                    Map.of("max", MAX_CODE_BYTES / 1000)));
        }
        if (code.indexOf('\0') >= 0) {
            throw new InvalidCodeSubmissionException(FieldErrors.of("code", ErrorCode.FIELD_INVALID));
        }
    }

    /** Réponse à l'apprenant d'après l'issue du service (pur) ; 503 si le service est occupé ou indisponible. */
    static PythonRunResult resultOf(String exerciseId, PythonRunOutcome outcome, int timeoutSeconds) {
        ErrorCode code = switch (outcome.status()) {
            case PythonRunOutcome.OK -> null;
            case PythonRunOutcome.SYNTAX_ERROR -> ErrorCode.CODE_RUN_SYNTAX_ERROR;
            case PythonRunOutcome.RUNTIME_ERROR -> ErrorCode.CODE_RUN_RUNTIME_ERROR;
            case PythonRunOutcome.TIMEOUT -> ErrorCode.CODE_RUN_TIMEOUT;
            case PythonRunOutcome.MEMORY_LIMIT -> ErrorCode.CODE_RUN_MEMORY_LIMIT;
            case PythonRunOutcome.OUTPUT_TRUNCATED -> ErrorCode.CODE_RUN_OUTPUT_TRUNCATED;
            case PythonRunOutcome.RUNNER_BUSY -> throw PythonRunnerUnavailableException.busy();
            default -> throw PythonRunnerUnavailableException.unavailable();
        };
        Map<String, Object> params = code == ErrorCode.CODE_RUN_TIMEOUT
                ? Map.of("seconds", timeoutSeconds) : Map.of();
        String stdout = outcome.stdout();
        String stderr = outcome.stderr();
        boolean stdoutTruncated = outcome.stdoutTruncated() || stdout.length() > MAX_OUTPUT_CHARS;
        boolean stderrTruncated = outcome.stderrTruncated() || stderr.length() > MAX_OUTPUT_CHARS;
        PythonError error = PythonRunOutcome.SYNTAX_ERROR.equals(outcome.status())
                || PythonRunOutcome.RUNTIME_ERROR.equals(outcome.status()) ? PythonError.parse(stderr) : null;
        return new PythonRunResult(exerciseId, outcome.status(), code == null ? null : code.name(), params,
                outcome.exitCode(), cut(stdout), cut(stderr), stdoutTruncated, stderrTruncated, outcome.durationMs(),
                timeoutSeconds, error);
    }

    private static String cut(String text) {
        if (text.length() <= MAX_OUTPUT_CHARS) {
            return text;
        }
        int end = MAX_OUTPUT_CHARS;
        if (Character.isHighSurrogate(text.charAt(end - 1))) {
            end--; // ne coupe pas un emoji en deux
        }
        return text.substring(0, end);
    }

    /** Remplace le client (tests : faux service d'exécution sans nouveau contexte Spring) ; renvoie le précédent. */
    PythonRunClient useClient(PythonRunClient newClient) {
        PythonRunClient previous = client;
        client = newClient;
        return previous;
    }
}
