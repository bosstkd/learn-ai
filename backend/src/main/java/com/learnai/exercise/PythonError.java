package com.learnai.exercise;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Story #250 : erreur Python lue dans la sortie d'erreur du service d'exécution (trace produite par
 * {@code python-runner/run.py}, fichier {@code <learner>}) : type ({@code SyntaxError}, {@code ZeroDivisionError}…),
 * ligne du code de l'apprenant (null si inconnue) et message. Pur.
 */
public record PythonError(String type, Integer line, String message) {

    private static final Pattern LEARNER_LINE = Pattern.compile("File \"<learner>\", line (\\d+)");
    private static final Pattern LAST_LINE = Pattern.compile("^([A-Za-z_][\\w.]*(?:Error|Exception|Exit|Interrupt|"
            + "Warning|Iteration))(?::\\s?(.*))?$");

    /** Erreur décrite par la fin de {@code stderr}, null si la sortie d'erreur ne se termine pas par une exception. */
    public static PythonError parse(String stderr) {
        if (stderr == null || stderr.isBlank()) {
            return null;
        }
        String[] lines = stderr.strip().split("\\R");
        String last = lines[lines.length - 1].strip();
        Matcher m = LAST_LINE.matcher(last);
        if (!m.matches()) {
            return null;
        }
        Integer line = null;
        Matcher at = LEARNER_LINE.matcher(stderr);
        while (at.find()) {
            line = Integer.valueOf(at.group(1));
        }
        String message = m.group(2) == null ? "" : m.group(2).strip();
        return new PythonError(m.group(1), line, message);
    }
}
