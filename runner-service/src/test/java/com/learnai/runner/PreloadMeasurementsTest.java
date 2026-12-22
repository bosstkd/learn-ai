package com.learnai.runner;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Story #351 : mesure du chargement des bibliothèques relevée dans la ligne signée de chaque validation. */
class PreloadMeasurementsTest {
    private static final String TOKEN = "ab".repeat(32);

    private static String line(String token, String json) {
        return "@@learnai-validation@@ " + token + " " + json + "\n";
    }

    @Test
    void theMeasureIsReadOnlyFromTheSingleLineSignedByTheToken() {
        String ok = "{\"load\":\"PASSED\",\"tests\":[\"PASSED\"],\"libraryLoadMs\":1234}";
        assertThat(PreloadMeasurements.libraryLoadMs(line(TOKEN, ok), TOKEN)).isEqualTo(1234L);
        // aucune bibliothèque tierce : pas de mesure
        assertThat(PreloadMeasurements.libraryLoadMs(line(TOKEN, "{\"load\":\"PASSED\",\"tests\":[]}"), TOKEN)).isNull();
        // ligne forgée par l'apprenant (autre jeton), ligne en double, valeurs invalides : ignorées
        assertThat(PreloadMeasurements.libraryLoadMs(line("cd".repeat(32), ok), TOKEN)).isNull();
        assertThat(PreloadMeasurements.libraryLoadMs(line(TOKEN, ok) + line(TOKEN, ok), TOKEN)).isNull();
        for (String bad : List.of("-1", "1.5", "\"12\"", "true", "99999999999")) {
            assertThat(PreloadMeasurements.libraryLoadMs(line(TOKEN, "{\"libraryLoadMs\":" + bad + "}"), TOKEN))
                    .as(bad).isNull();
        }
        assertThat(PreloadMeasurements.libraryLoadMs(line(TOKEN, "not json"), TOKEN)).isNull();
        assertThat(PreloadMeasurements.libraryLoadMs(null, TOKEN)).isNull();
    }

    @Test
    void theSnapshotComparesTheNinetiethPercentileWithTheBudget() {
        PreloadMeasurements.Snapshot empty = PreloadMeasurements.Snapshot.of(List.of(), 5000, 0, 0);
        assertThat(empty.measured()).isZero();
        assertThat(empty.lastMs()).isNull();
        assertThat(empty.withinBudget()).isTrue();
        List<Long> window = List.of(100L, 200L, 300L, 400L, 500L, 600L, 700L, 800L, 900L, 6000L);
        PreloadMeasurements.Snapshot s = PreloadMeasurements.Snapshot.of(window, 5000, 10, 1);
        assertThat(s.lastMs()).isEqualTo(6000L);
        assertThat(s.maxMs()).isEqualTo(6000L);
        assertThat(s.p90Ms()).isEqualTo(900L);
        assertThat(s.withinBudget()).isTrue(); // un seul dépassement sur dix : le budget tient
        PreloadMeasurements.Snapshot over = PreloadMeasurements.Snapshot.of(List.of(5200L, 5600L), 5000, 2, 2);
        assertThat(over.p90Ms()).isEqualTo(5600L);
        assertThat(over.withinBudget()).isFalse();
    }

    @Test
    void recordedMeasuresAreKeptInABoundedWindowAndCountedAgainstTheBudget() {
        PreloadMeasurements measures = new PreloadMeasurements(1000);
        measures.record(line(TOKEN, "{\"load\":\"PASSED\",\"tests\":[]}"), TOKEN); // rien à relever
        assertThat(measures.snapshot().measured()).isZero();
        for (int i = 0; i < PreloadMeasurements.WINDOW + 5; i++) {
            measures.record(line(TOKEN, "{\"libraryLoadMs\":" + (i < 5 ? 2000 : 10) + "}"), TOKEN);
        }
        PreloadMeasurements.Snapshot s = measures.snapshot();
        assertThat(s.measured()).isEqualTo(PreloadMeasurements.WINDOW + 5);
        assertThat(s.overBudget()).isEqualTo(5);
        assertThat(s.maxMs()).isEqualTo(10L); // les 5 premières sont sorties de la fenêtre
        assertThat(s.budgetMs()).isEqualTo(1000);
    }
}
