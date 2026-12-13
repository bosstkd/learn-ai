package com.learnai.progress;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Story #161 : temps de lecture actif minimal d'une section terminée (règle pure). */
class ReadingCompletionTest {

    @Test
    void theRequiredTimeIsTheWordCountReadAtASkimmingSpeedWithinBounds() {
        assertThat(ReadingCompletion.requiredSeconds(400, 600)).isEqualTo(40);
        assertThat(ReadingCompletion.requiredSeconds(401, 600)).isEqualTo(41); // arrondi supérieur
        assertThat(ReadingCompletion.requiredSeconds(10, 600)).isEqualTo(ReadingCompletion.MIN_SECONDS);
        assertThat(ReadingCompletion.requiredSeconds(0, 600)).isEqualTo(ReadingCompletion.MIN_SECONDS);
        assertThat(ReadingCompletion.requiredSeconds(5000, 600)).isEqualTo(ReadingCompletion.MAX_SECONDS);
        assertThat(ReadingCompletion.requiredSeconds(400, 0)).isZero(); // règle désactivée
        assertThat(ReadingCompletion.requiredSeconds(400, -1)).isZero();
    }

    @Test
    void aSectionScrolledThroughFasterThanASkimIsNeverLongEnough() {
        // section la plus longue admise (800 mots) : 80 s exigées ; un défilement d'une seconde n'y suffit pas
        int required = ReadingCompletion.requiredSeconds(800, ReadingCompletion.DEFAULT_SKIM_WORDS_PER_MINUTE);
        assertThat(required).isEqualTo(80);
        assertThat(ReadingCompletion.missingSeconds(required, 1)).isEqualTo(79);
        assertThat(ReadingCompletion.missingSeconds(required, 80)).isZero();
        assertThat(ReadingCompletion.missingSeconds(required, 500)).isZero();
        assertThat(ReadingCompletion.missingSeconds(required, -3)).isEqualTo(80);
    }
}
