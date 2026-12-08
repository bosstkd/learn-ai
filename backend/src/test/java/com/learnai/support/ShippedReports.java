package com.learnai.support;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * Rapports VERSIONNÉS écrits par les tests et lus sans build par {@code scripts/course-review.py} (rapport de tri des
 * liens, story #102/#103 ; rapport des difficultés des exemples, story #105). Hors mode strict, un rapport périmé est
 * RÉGÉNÉRÉ (il suffit de le committer) ; en mode strict ({@code CI} non vide, {@code LEARNAI_RELEASE=1} ou
 * {@code LEARNAI_TRIAGE_STRICT=1}) il fait échouer le test ; {@code LEARNAI_UPDATE_TRIAGE=1} (ou
 * {@code -Dlearnai.update-triage=true}) force l'écriture.
 */
public final class ShippedReports {

    /** Que faire d'un rapport versionné (pur). */
    public enum Action { KEEP, WRITE, FAIL }

    private ShippedReports() {
    }

    public static Action action(boolean upToDate, boolean force, boolean strict) {
        if (force) {
            return Action.WRITE;
        }
        if (upToDate) {
            return Action.KEEP;
        }
        return strict ? Action.FAIL : Action.WRITE;
    }

    /** Mode strict : CI, diffusion publique, ou demandé explicitement (pur). */
    public static boolean strict(Map<String, String> env) {
        String ci = env.getOrDefault("CI", "");
        return (!ci.isBlank() && !"false".equalsIgnoreCase(ci) && !"0".equals(ci))
                || "1".equals(env.get("LEARNAI_RELEASE")) || "1".equals(env.get("LEARNAI_TRIAGE_STRICT"));
    }

    /** Régénère {@code file} si besoin (voir la classe) puis vérifie qu'il correspond à {@code report}. */
    public static void check(Path file, Object report) throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        boolean upToDate = Files.exists(file) && mapper.readTree(file.toFile()).equals(mapper.valueToTree(report));
        boolean force = "1".equals(System.getenv("LEARNAI_UPDATE_TRIAGE")) || Boolean.getBoolean("learnai.update-triage");
        if (action(upToDate, force, strict(System.getenv())) == Action.WRITE) {
            Files.writeString(file, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(report) + "\n");
            if (!upToDate) {
                System.err.println("WARNING: " + file + " was out of date and has been regenerated: "
                        + "commit it with your course or exam change.");
            }
        }
        assertThat(Files.exists(file)).as(file + " is shipped").isTrue();
        assertThat(mapper.readTree(file.toFile())).as(file + " is out of date (strict mode: CI, LEARNAI_RELEASE or "
                + "LEARNAI_TRIAGE_STRICT): run the backend tests locally, they regenerate it, then commit it")
                .isEqualTo(mapper.valueToTree(report));
    }
}
