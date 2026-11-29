package com.learnai.auth;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import javax.crypto.SecretKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Émission et vérification des jetons JWT (HS256) d'authentification.
 *
 * <p>Expiration glissante : un jeton vaut {@code ttl} (7 jours par défaut) et, dès qu'il a plus de
 * {@code renewAfter} d'ancienneté, toute requête authentifiée en reçoit un nouveau
 * ({@link #renewIfStale}). La session n'expire donc qu'après {@code ttl} d'inactivité.
 */
@Service
public class JwtService {

    private static final Logger LOG = LoggerFactory.getLogger(JwtService.class);
    static final Duration DEFAULT_RENEW_AFTER = Duration.ofHours(1);

    /** Contenu vérifié d'un jeton. */
    public record Session(String userId, String email, Instant issuedAt) {
    }

    private final SecretKey key;
    private final Duration ttl;
    private final Duration renewAfter;
    private final Clock clock;

    @Autowired
    public JwtService(@Value("${app.jwt.secret:}") String secret,
                      @Value("${app.jwt.ttl:P7D}") Duration ttl,
                      @Value("${app.jwt.renew-after:PT1H}") Duration renewAfter,
                      Clock clock) {
        if (ttl.isNegative() || ttl.isZero() || renewAfter.isNegative() || renewAfter.compareTo(ttl) >= 0) {
            throw new IllegalStateException("JWT_TTL must be positive and greater than JWT_RENEW_AFTER.");
        }
        this.key = buildKey(secret);
        this.ttl = ttl;
        this.renewAfter = renewAfter;
        this.clock = clock;
    }

    public JwtService(String secret, Duration ttl, Clock clock) {
        this(secret, ttl, ttl.compareTo(DEFAULT_RENEW_AFTER) > 0 ? DEFAULT_RENEW_AFTER : Duration.ZERO, clock);
    }

    private static SecretKey buildKey(String secret) {
        if (secret == null || secret.isBlank()) {
            LOG.warn("JWT_SECRET is not set: using a random key; tokens will not survive a restart.");
            byte[] random = new byte[32];
            new SecureRandom().nextBytes(random);
            return Keys.hmacShaKeyFor(random);
        }
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalStateException("JWT_SECRET must be at least 32 bytes long.");
        }
        return Keys.hmacShaKeyFor(bytes);
    }

    public String generate(String userId, String email) {
        Instant now = Instant.now(clock);
        return Jwts.builder()
                .subject(userId)
                .claim("email", email)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(ttl)))
                .signWith(key)
                .compact();
    }

    /** Retourne l'identifiant utilisateur si le jeton est valide. */
    public Optional<String> verify(String token) {
        return parse(token).map(Session::userId);
    }

    /** Vérifie signature et expiration ; vide si le jeton est invalide ou sans sujet. */
    public Optional<Session> parse(String token) {
        try {
            Claims claims = Jwts.parser().verifyWith(key).clock(() -> Date.from(Instant.now(clock)))
                    .build().parseSignedClaims(token).getPayload();
            if (claims.getSubject() == null || claims.getIssuedAt() == null) {
                return Optional.empty();
            }
            return Optional.of(new Session(claims.getSubject(), claims.get("email", String.class),
                    claims.getIssuedAt().toInstant()));
        } catch (JwtException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /** Nouveau jeton si la session a été émise il y a plus de {@code renewAfter}, sinon vide. */
    public Optional<String> renewIfStale(Session session) {
        Instant now = Instant.now(clock);
        return session.issuedAt().plus(renewAfter).isAfter(now)
                ? Optional.empty()
                : Optional.of(generate(session.userId(), session.email()));
    }
}
