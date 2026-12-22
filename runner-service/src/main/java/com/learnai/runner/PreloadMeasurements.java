package com.learnai.runner;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Story #351 : durée RÉELLE du chargement des bibliothèques tierces (pandas, scikit-learn...) mesurée à CHAQUE
 * validation par le harnais (champ {@code libraryLoadMs} de la ligne signée de validate.py) et comparée au budget
 * {@link RunnerProperties#preloadAllowance()} : on ne dépend plus du seul passage CI pour savoir si le budget de 5 s
 * suffit sous 0,5 CPU. Les {@link #WINDOW} dernières mesures sont gardées en mémoire et exposées par GET /api/health
 * ({@code preload}) ; une mesure au-delà du budget est journalisée (WARN).
 */
public class PreloadMeasurements {
    static final int WINDOW = 200;
    static final long MAX_MS = 10_000_000L;
    private static final String MARKER = "@@learnai-validation@@";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Logger LOG = LoggerFactory.getLogger(PreloadMeasurements.class);

    private final long budgetMs;
    private final Deque<Long> samples = new ArrayDeque<>();
    private long overBudget;
    private long total;

    public PreloadMeasurements(long budgetMs) {
        this.budgetMs = budgetMs;
    }

    /** État exposé : budget, nombre de mesures, dernière, maximum et 90e centile de la fenêtre, dépassements. */
    public record Snapshot(long budgetMs, long measured, Long lastMs, Long maxMs, Long p90Ms, long overBudget,
                           boolean withinBudget) {
        /** Pur : {@code window} = mesures récentes (la dernière en fin), {@code total}/{@code overBudget} = cumuls. */
        static Snapshot of(List<Long> window, long budgetMs, long total, long overBudget) {
            if (window.isEmpty()) {
                return new Snapshot(budgetMs, total, null, null, null, overBudget, true);
            }
            List<Long> sorted = new ArrayList<>(window);
            Collections.sort(sorted);
            long p90 = sorted.get((int) Math.ceil(0.9 * sorted.size()) - 1);
            long max = sorted.get(sorted.size() - 1);
            return new Snapshot(budgetMs, total, window.get(window.size() - 1), max, p90, overBudget, p90 <= budgetMs);
        }
    }

    /**
     * Pur : {@code libraryLoadMs} de l'UNIQUE ligne signée par {@code token} dans la sortie du harnais (null si
     * absente : aucune bibliothèque tierce, ligne manquante ou en double, valeur invalide).
     */
    static Long libraryLoadMs(String stdout, String token) {
        if (stdout == null || token == null || token.isBlank()) {
            return null;
        }
        String prefix = MARKER + " " + token + " ";
        List<String> signed = stdout.lines().filter(line -> line.startsWith(prefix)).toList();
        if (signed.size() != 1) {
            return null;
        }
        try {
            JsonNode value = JSON.readTree(signed.get(0).substring(prefix.length())).path("libraryLoadMs");
            if (!value.isIntegralNumber() || value.asLong() < 0 || value.asLong() > MAX_MS) {
                return null;
            }
            return value.asLong();
        } catch (Exception e) {
            return null;
        }
    }

    /** Relève la mesure d'une validation (rien si elle n'en porte pas). */
    public void record(String stdout, String token) {
        Long measured = libraryLoadMs(stdout, token);
        if (measured == null) {
            return;
        }
        synchronized (this) {
            samples.addLast(measured);
            while (samples.size() > WINDOW) {
                samples.removeFirst();
            }
            total++;
            if (measured > budgetMs) {
                overBudget++;
            }
        }
        if (measured > budgetMs) {
            LOG.warn("Library preload took {} ms, more than its budget of {} ms (RUNNER_PRELOAD_ALLOWANCE): the excess "
                    + "is taken from the deadline of the tests.", measured, budgetMs);
        }
    }

    public synchronized Snapshot snapshot() {
        return Snapshot.of(new ArrayList<>(samples), budgetMs, total, overBudget);
    }
}
