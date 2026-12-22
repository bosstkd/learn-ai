package com.learnai.runner;

import java.time.Duration;
import java.util.Locale;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Réglages du service d'exécution (préfixe {@code runner}, variables RUNNER_*). Les limites de la story #248 sont des
 * PLAFONDS : la configuration peut les abaisser (tests), jamais les dépasser (démarrage refusé).
 */
@ConfigurationProperties("runner")
public record RunnerProperties(String dockerUrl, String dockerApiVersion, String image, Duration timeout,
                               long memoryBytes, long nanoCpus, long pidsLimit, String tmpfsSize, String user,
                               int maxOutputBytes, int maxConcurrent, Duration queueWait, int maxCodeLength,
                               String journalDir, Duration cleanupInterval, Duration preloadAllowance) {

    public static final Duration MAX_TIMEOUT = Duration.ofSeconds(10);
    public static final long MAX_MEMORY_BYTES = 256L * 1024 * 1024;
    public static final long MAX_NANO_CPUS = 500_000_000L;
    public static final long MAX_PIDS = 64;
    public static final long MAX_TMPFS_BYTES = 64L * 1024 * 1024;
    public static final String NON_ROOT_USER = "65534:65534";
    public static final int MAX_OUTPUT_BYTES = 64 * 1024;
    public static final int MAX_CONCURRENT = 4;
    public static final Duration MAX_QUEUE_WAIT = Duration.ofSeconds(5);
    public static final int MAX_CODE_LENGTH = 20_000;
    /**
     * Story #339 : budget PROPRE au chargement des bibliothèques tierces (numpy, pandas, scikit-learn) d'une
     * VALIDATION, en plus de {@link #MAX_TIMEOUT} : le chargement ne réduit plus l'échéance des tests cachés (seul son
     * excédent). Un conteneur de validation vit au plus timeout + preloadAllowance ; une exécution « Run » jamais.
     */
    public static final Duration MAX_PRELOAD_ALLOWANCE = Duration.ofSeconds(5);

    public RunnerProperties {
        dockerUrl = blankTo(dockerUrl, "http://docker-proxy:2375").replaceAll("/+$", "");
        dockerApiVersion = blankTo(dockerApiVersion, "v1.41");
        image = blankTo(image, "learnai-python-runner:1.8.0");
        timeout = timeout == null ? MAX_TIMEOUT : timeout;
        memoryBytes = memoryBytes <= 0 ? MAX_MEMORY_BYTES : memoryBytes;
        nanoCpus = nanoCpus <= 0 ? MAX_NANO_CPUS : nanoCpus;
        pidsLimit = pidsLimit <= 0 ? MAX_PIDS : pidsLimit;
        tmpfsSize = blankTo(tmpfsSize, "64m");
        user = blankTo(user, NON_ROOT_USER);
        maxOutputBytes = maxOutputBytes <= 0 ? MAX_OUTPUT_BYTES : maxOutputBytes;
        maxConcurrent = maxConcurrent <= 0 ? MAX_CONCURRENT : maxConcurrent;
        queueWait = queueWait == null ? MAX_QUEUE_WAIT : queueWait;
        maxCodeLength = maxCodeLength <= 0 ? MAX_CODE_LENGTH : maxCodeLength;
        journalDir = journalDir == null ? "" : journalDir.trim();
        cleanupInterval = cleanupInterval == null ? Duration.ofMinutes(1) : cleanupInterval;
        preloadAllowance = preloadAllowance == null ? MAX_PRELOAD_ALLOWANCE : preloadAllowance;
        require(!timeout.isNegative() && !timeout.isZero() && timeout.compareTo(MAX_TIMEOUT) <= 0, "runner.timeout <= 10 s");
        require(memoryBytes <= MAX_MEMORY_BYTES, "runner.memory-bytes <= 256 MiB");
        require(nanoCpus <= MAX_NANO_CPUS, "runner.nano-cpus <= 0.5 CPU");
        require(pidsLimit <= MAX_PIDS, "runner.pids-limit <= 64");
        require(tmpfsBytes(tmpfsSize) <= MAX_TMPFS_BYTES, "runner.tmpfs-size <= 64m");
        require(NON_ROOT_USER.equals(user), "runner.user must be 65534:65534 (non root)");
        require(maxOutputBytes <= MAX_OUTPUT_BYTES, "runner.max-output-bytes <= 64 KiB");
        require(maxConcurrent <= MAX_CONCURRENT, "runner.max-concurrent <= 4");
        require(!queueWait.isNegative() && queueWait.compareTo(MAX_QUEUE_WAIT) <= 0, "runner.queue-wait <= 5 s");
        require(maxCodeLength <= MAX_CODE_LENGTH, "runner.max-code-length <= 20000");
        require(!preloadAllowance.isNegative() && preloadAllowance.compareTo(MAX_PRELOAD_ALLOWANCE) <= 0,
                "runner.preload-allowance between 0 and 5 s");
        require(dockerUrl.matches("https?://.+"), "runner.docker-url must be an http(s) URL");
    }

    /** Réglages par défaut (= plafonds de la story) vers un proxy donné : tests et outils. */
    public static RunnerProperties defaults(String dockerUrl) {
        return new RunnerProperties(dockerUrl, null, null, null, 0, 0, 0, null, null, 0, 0, null, 0, null, null, null);
    }

    /** Story #339 : durée maximale d'un conteneur de VALIDATION (échéance + budget de chargement). */
    public Duration validationTimeout() {
        return timeout.plus(preloadAllowance);
    }

    /** Taille tmpfs Docker (« 64m », « 65536k », octets) en octets. */
    static long tmpfsBytes(String size) {
        String s = size.trim().toLowerCase(Locale.ROOT);
        if (!s.matches("[0-9]+[kmg]?")) {
            throw new IllegalArgumentException("invalid runner.tmpfs-size: " + size);
        }
        char unit = s.charAt(s.length() - 1);
        long factor = switch (unit) {
            case 'k' -> 1024L;
            case 'm' -> 1024L * 1024;
            case 'g' -> 1024L * 1024 * 1024;
            default -> 1L;
        };
        String digits = Character.isDigit(unit) ? s : s.substring(0, s.length() - 1);
        return Long.parseLong(digits) * factor;
    }

    private static String blankTo(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }
}
