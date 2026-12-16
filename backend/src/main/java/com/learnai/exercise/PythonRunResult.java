package com.learnai.exercise;

import java.util.Map;

/**
 * Story #250 : réponse 200 de {@code POST /api/exercises/{id}/run}. {@code status} = statut stable du service
 * d'exécution (OK, SYNTAX_ERROR, RUNTIME_ERROR, TIMEOUT, MEMORY_LIMIT, OUTPUT_TRUNCATED) ; {@code code}/{@code params}
 * = message traduit par l'interface ({@code errors.<code>}, codes {@code CODE_RUN_*} ; null pour OK) ; sorties
 * standard et d'erreur SÉPARÉES (tronquées : drapeaux) ; {@code error} = erreur Python (type, ligne, message) lue dans
 * la sortie d'erreur, null sinon ; {@code timeoutSeconds} = délai d'exécution annoncé.
 */
public record PythonRunResult(String exerciseId, String status, String code, Map<String, Object> params,
                              Integer exitCode, String stdout, String stderr, boolean stdoutTruncated,
                              boolean stderrTruncated, long durationMs, int timeoutSeconds, PythonError error) {
}
