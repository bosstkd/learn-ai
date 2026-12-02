package com.learnai.auth;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

/**
 * Preuve de travail d'inscription (« captcha » sans service tiers ni cookie) : chaque inscription exige un
 * calcul d'environ 2^difficulty empreintes SHA-256 côté navigateur (≈ 1 s), ce qui rend coûteuse une création
 * de comptes en masse, même répartie sur de nombreuses IP (la limite par IP reste en place).
 * Défi = {@code aléa.expiration.difficulté.signature} signé HMAC (clé dérivée du secret JWT : valable sur toutes
 * les instances), sans état jusqu'à son utilisation ; usage unique (collection {@code registration_challenges},
 * TTL). {@code REGISTER_POW_DIFFICULTY=0} désactive le contrôle.
 * <p>
 * Difficulté ADAPTATIVE : pendant une vague d'inscriptions (toutes IP confondues, {@link RegistrationVolume}), la
 * difficulté monte d'un bit (coût doublé) dès {@code REGISTER_POW_ADAPTIVE_THRESHOLD} inscriptions récentes, puis
 * d'un bit à chaque doublement du volume, au plus {@code REGISTER_POW_MAX_EXTRA_BITS} bits ({@link #extraBits}) :
 * une création de comptes en masse coûte de plus en plus cher, même avec beaucoup d'adresses IP. Un défi émis
 * juste avant une hausse reste accepté avec un bit de moins (jamais sous la difficulté de base).
 */
@Service
public class RegistrationChallengeService {

    static final String KEY_PURPOSE = "learnai-registration-challenge";
    public static final int MAX_DIFFICULTY = 30;

    private static final Logger LOG = LoggerFactory.getLogger(RegistrationChallengeService.class);

    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();
    private final SecureRandom random = new SecureRandom();
    private final MongoTemplate mongo;
    private final Clock clock;
    private final byte[] key;
    private final int difficulty;
    private final Duration ttl;
    private final RegistrationVolume volume;
    private final long adaptiveThreshold;
    private final int maxExtraBits;
    private volatile int lastLoggedExtra;

    /** Difficulté fixe (sans adaptation au volume). */
    public RegistrationChallengeService(MongoTemplate mongo, Clock clock, JwtService jwtService, int difficulty,
                                        Duration ttl) {
        this(mongo, clock, jwtService, difficulty, ttl, RegistrationVolume.NONE, 0, 0);
    }

    @Autowired
    public RegistrationChallengeService(MongoTemplate mongo, Clock clock, JwtService jwtService,
                                        @Value("${app.registration.pow-difficulty:17}") int difficulty,
                                        @Value("${app.registration.challenge-ttl:PT10M}") Duration ttl,
                                        RegistrationVolume volume,
                                        @Value("${app.registration.pow-adaptive-threshold:50}") long adaptiveThreshold,
                                        @Value("${app.registration.pow-max-extra-bits:6}") int maxExtraBits) {
        if (adaptiveThreshold < 0 || maxExtraBits < 0) {
            throw new IllegalStateException("REGISTER_POW_ADAPTIVE_THRESHOLD and REGISTER_POW_MAX_EXTRA_BITS must be >= 0.");
        }
        if (difficulty < 0 || difficulty > MAX_DIFFICULTY) {
            throw new IllegalStateException("REGISTER_POW_DIFFICULTY must be between 0 and " + MAX_DIFFICULTY + ".");
        }
        if (ttl.isNegative() || ttl.isZero()) {
            throw new IllegalStateException("REGISTER_CHALLENGE_TTL must be positive.");
        }
        this.mongo = mongo;
        this.clock = clock;
        this.key = jwtService.derivedKey(KEY_PURPOSE);
        this.difficulty = difficulty;
        this.ttl = ttl;
        this.volume = volume;
        this.adaptiveThreshold = adaptiveThreshold;
        this.maxExtraBits = maxExtraBits;
    }

    /** Difficulté de base (configurée). */
    public int difficulty() {
        return difficulty;
    }

    /** Difficulté exigée maintenant : base + bits ajoutés selon le volume récent d'inscriptions. */
    public int currentDifficulty() {
        if (difficulty == 0 || adaptiveThreshold == 0 || maxExtraBits == 0) {
            return difficulty;
        }
        int extra = extraBits(volume.recent(), adaptiveThreshold, maxExtraBits);
        if (extra != lastLoggedExtra) {
            lastLoggedExtra = extra;
            if (extra > 0) {
                LOG.warn("Sign-up wave: registration proof of work raised by {} bit(s) (x{} cost).", extra, 1L << extra);
            } else {
                LOG.info("Registration proof of work back to its base difficulty ({} bits).", difficulty);
            }
        }
        return Math.min(MAX_DIFFICULTY, difficulty + extra);
    }

    /**
     * Bits ajoutés (fonction pure) : 0 sous le seuil, puis 1 + log2(volume / seuil) (un bit par doublement),
     * plafonné à {@code maxExtra}.
     */
    static int extraBits(double recent, long threshold, int maxExtra) {
        if (threshold <= 0 || recent < threshold) {
            return 0;
        }
        int doublings = 63 - Long.numberOfLeadingZeros((long) Math.floor(recent / threshold));
        return Math.min(maxExtra, 1 + doublings);
    }

    public RegistrationChallengeResponse issue() {
        int current = currentDifficulty();
        byte[] nonce = new byte[16];
        random.nextBytes(nonce);
        Instant expiresAt = clock.instant().plus(ttl);
        String payload = B64.encodeToString(nonce) + "." + expiresAt.getEpochSecond() + "." + current;
        return new RegistrationChallengeResponse(payload + "." + sign(payload), current, expiresAt);
    }

    /**
     * Vérifie la preuve puis consomme le défi ; sans effet si le contrôle est désactivé.
     * @throws InvalidRegistrationProofException preuve absente, falsifiée, expirée, insuffisante ou rejouée
     */
    public void verify(RegistrationProof proof) {
        if (difficulty == 0) {
            return;
        }
        if (proof == null || proof.challenge() == null || proof.nonce() == null || proof.nonce().isEmpty()) {
            throw new InvalidRegistrationProofException();
        }
        String[] parts = proof.challenge().split("\\.");
        if (parts.length != 4) {
            throw new InvalidRegistrationProofException();
        }
        String payload = parts[0] + "." + parts[1] + "." + parts[2];
        if (!MessageDigest.isEqual(sign(payload).getBytes(StandardCharsets.US_ASCII),
                parts[3].getBytes(StandardCharsets.US_ASCII))) {
            throw new InvalidRegistrationProofException();
        }
        Instant expiresAt;
        int required;
        try {
            expiresAt = Instant.ofEpochSecond(Long.parseLong(parts[1]));
            required = Integer.parseInt(parts[2]);
        } catch (NumberFormatException e) {
            throw new InvalidRegistrationProofException();
        }
        // Un défi émis avant une hausse de la difficulté de base n'est plus accepté ; pendant une vague, un bit de
        // tolérance (défi obtenu juste avant une hausse adaptative).
        int minimum = Math.max(difficulty, currentDifficulty() - 1);
        if (!clock.instant().isBefore(expiresAt) || required < minimum
                || leadingZeroBits(sha256(proof.challenge() + ":" + proof.nonce())) < required) {
            throw new InvalidRegistrationProofException();
        }
        try {
            mongo.insert(new UsedRegistrationChallenge(parts[0], expiresAt));
        } catch (DuplicateKeyException e) {
            throw new InvalidRegistrationProofException();
        }
        volume.record();
    }

    static int leadingZeroBits(byte[] hash) {
        int bits = 0;
        for (byte b : hash) {
            if (b == 0) {
                bits += 8;
                continue;
            }
            return bits + Integer.numberOfLeadingZeros(b & 0xff) - 24;
        }
        return bits;
    }

    static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private String sign(String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return B64.encodeToString(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
