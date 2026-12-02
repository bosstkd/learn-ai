package com.learnai.auth;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Règles pures de la preuve de travail adaptative. */
class RegistrationVolumeTest {

    @Test
    void oneExtraBitPerDoublingAboveTheThresholdThenCapped() {
        assertThat(RegistrationChallengeService.extraBits(0, 50, 6)).isZero();
        assertThat(RegistrationChallengeService.extraBits(49.9, 50, 6)).isZero();
        assertThat(RegistrationChallengeService.extraBits(50, 50, 6)).isEqualTo(1);
        assertThat(RegistrationChallengeService.extraBits(99, 50, 6)).isEqualTo(1);
        assertThat(RegistrationChallengeService.extraBits(100, 50, 6)).isEqualTo(2);
        assertThat(RegistrationChallengeService.extraBits(400, 50, 6)).isEqualTo(4);
        assertThat(RegistrationChallengeService.extraBits(1_000_000, 50, 6)).isEqualTo(6);
        assertThat(RegistrationChallengeService.extraBits(1_000_000, 0, 6)).isZero();
    }

    @Test
    void thePreviousWindowFadesOutAsTheCurrentOneElapses() {
        assertThat(RegistrationVolume.weighted(10, 100, 0)).isEqualTo(110);
        assertThat(RegistrationVolume.weighted(10, 100, 0.25)).isEqualTo(85);
        assertThat(RegistrationVolume.weighted(10, 100, 1)).isEqualTo(10);
        assertThat(RegistrationVolume.weighted(10, 100, 2)).isEqualTo(10);
    }
}
