package com.learnai.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;

class RegistrationChallengeServiceTest {

    private static final String SECRET = "0123456789abcdef0123456789abcdef0123456789";

    /** Horloge réglable. */
    static final class MutableClock extends Clock {
        Instant now = Instant.parse("2026-12-02T10:00:00Z");
        public ZoneOffset getZone() { return ZoneOffset.UTC; }
        public Clock withZone(java.time.ZoneId zone) { return this; }
        public Instant instant() { return now; }
    }

    private final MutableClock clock = new MutableClock();
    private final MongoTemplate mongo = mock(MongoTemplate.class);

    private RegistrationChallengeService service(int difficulty) {
        return new RegistrationChallengeService(mongo, clock, new JwtService(SECRET, Duration.ofDays(7), clock),
                difficulty, Duration.ofMinutes(10));
    }

    @Test
    void leadingZeroBitsCountsBitsNotBytes() {
        assertThat(RegistrationChallengeService.leadingZeroBits(HexFormat.of().parseHex("00ff"))).isEqualTo(8);
        assertThat(RegistrationChallengeService.leadingZeroBits(HexFormat.of().parseHex("0010"))).isEqualTo(11);
        assertThat(RegistrationChallengeService.leadingZeroBits(HexFormat.of().parseHex("8000"))).isZero();
        assertThat(RegistrationChallengeService.leadingZeroBits(new byte[2])).isEqualTo(16);
        // Vecteur partagé avec le front (tests/proofOfWork.test.js).
        assertThat(HexFormat.of().formatHex(RegistrationChallengeService.sha256("abc")))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    @Test
    void anExpiredChallengeIsRejected() {
        RegistrationChallengeService service = service(4);
        String challenge = service.issue().challenge();
        String nonce = RegistrationProofIntegrationTest.solve(challenge, 4);
        clock.now = clock.now.plus(Duration.ofMinutes(10));
        assertThatThrownBy(() -> service.verify(new RegistrationProof(challenge, nonce)))
                .isInstanceOf(InvalidRegistrationProofException.class);
    }

    @Test
    void aChallengeIssuedBeforeADifficultyIncreaseIsRejected() {
        String challenge = service(2).issue().challenge();
        String nonce = RegistrationProofIntegrationTest.solve(challenge, 2);
        assertThatThrownBy(() -> service(6).verify(new RegistrationProof(challenge, nonce)))
                .isInstanceOf(InvalidRegistrationProofException.class);
    }

    @Test
    void aReplayedChallengeIsRejected() {
        RegistrationChallengeService service = service(4);
        String challenge = service.issue().challenge();
        String nonce = RegistrationProofIntegrationTest.solve(challenge, 4);
        assertThatCode(() -> service.verify(new RegistrationProof(challenge, nonce))).doesNotThrowAnyException();
        when(mongo.insert(any(UsedRegistrationChallenge.class))).thenThrow(new DuplicateKeyException("dup"));
        assertThatThrownBy(() -> service.verify(new RegistrationProof(challenge, nonce)))
                .isInstanceOf(InvalidRegistrationProofException.class);
    }

    @Test
    void difficultyZeroDisablesTheCheck() {
        assertThatCode(() -> service(0).verify(null)).doesNotThrowAnyException();
        assertThatThrownBy(() -> service(31)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void anAddressPaysOneMoreBitPerRecentRegistrationFromTheThresholdOnCapped() {
        assertThat(RegistrationChallengeService.addressExtraBits(0, 2, 8)).isZero();
        assertThat(RegistrationChallengeService.addressExtraBits(1.9, 2, 8)).isZero();
        assertThat(RegistrationChallengeService.addressExtraBits(2, 2, 8)).isEqualTo(1);
        assertThat(RegistrationChallengeService.addressExtraBits(5.5, 2, 8)).isEqualTo(4);
        assertThat(RegistrationChallengeService.addressExtraBits(500, 2, 8)).isEqualTo(8);
        assertThat(RegistrationChallengeService.addressExtraBits(500, 0, 8)).isZero();
    }
}
