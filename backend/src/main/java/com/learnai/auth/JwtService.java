package com.learnai.auth;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Émission et vérification des jetons JWT (HS256) d'authentification.
 *
 * <p>Expiration glissante : un jeton vaut {@code ttl} (7 jours par défaut) et, dès qu'il a plus de
 * {@code renewAfter} d'ancienneté, toute requête authentifiée en reçoit un nouveau
 * ({@link #renewIfStale}). La session expire après {@code ttl} d'inactivité.
 *
 * <p>Durée maximale absolue : le début de la session (claim {@code sat}, epoch en millisecondes) est conservé par
 * les renouvellements ; aucun jeton n'expire après {@code sat + maxSessionAge} (30 jours par défaut,
 * {@code JWT_MAX_SESSION_AGE}) : l'utilisateur doit alors se reconnecter, même s'il est resté actif.
 * Un jeton émis avant l'introduction du claim prend sa date d'émission comme début de session.
 */
@Service
public class JwtService {

    static final Duration DEFAULT_RENEW_AFTER = Duration.ofHours(1);
    static final Duration DEFAULT_MAX_SESSION_AGE = Duration.ofDays(30);
    static final String SESSION_START_CLAIM = "sat";

    /**
     * Contenu vérifié d'un jeton. {@code sessionId} (claim {@code sid}) identifie la session ouverte
     * à la connexion : il est conservé lors des renouvellements et révoqué à la déconnexion. {@code startedAt} :
     * ouverture de la session (connexion) ; {@code expiresAt} : expiration de ce jeton (null si inconnue).
     */
    public record Session(String userId, String email, Instant issuedAt, String sessionId, Instant startedAt,
                          Instant expiresAt) {

        public Session(String userId, String email, Instant issuedAt, String sessionId) {
            this(userId, email, issuedAt, sessionId, issuedAt, null);
        }
    }

    /**
     * Clé dérivée du secret JWT pour un autre usage (HMAC-SHA256(secret, purpose)) : partagée par toutes les
     * instances, sans réutiliser la clé des sessions telle quelle.
     */
    public byte[] derivedKey(String purpose) {
        try {
            javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec(key.getEncoded(), "HmacSHA256"));
            return mac.doFinal(purpose.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Jeton émis et sa date d'expiration. */
    public record IssuedToken(String token, Instant expiresAt, String sessionId) {
    }

    private final SecretKey key;
    private final Duration ttl;
    private final Duration renewAfter;
    private final Duration maxSessionAge;
    private final Clock clock;

    @Autowired
    public JwtService(@Value("${app.jwt.secret:}") String secret,
                      @Value("${app.jwt.secret-file:}") String secretFile,
                      @Value("${app.jwt.secret-required:false}") boolean secretRequired,
                      @Value("${app.jwt.ttl:P7D}") Duration ttl,
                      @Value("${app.jwt.renew-after:PT1H}") Duration renewAfter,
                      @Value("${app.jwt.max-session-age:P30D}") Duration maxSessionAge,
                      Clock clock) {
        if (ttl.isNegative() || ttl.isZero() || renewAfter.isNegative() || renewAfter.compareTo(ttl) >= 0) {
            throw new IllegalStateException("JWT_TTL must be positive and greater than JWT_RENEW_AFTER.");
        }
        if (maxSessionAge.compareTo(ttl) < 0) {
            throw new IllegalStateException("JWT_MAX_SESSION_AGE must be greater than or equal to JWT_TTL.");
        }
        this.key = Keys.hmacShaKeyFor(JwtSecrets.resolve(secret, secretFile, secretRequired));
        this.ttl = ttl;
        this.renewAfter = renewAfter;
        this.maxSessionAge = maxSessionAge;
        this.clock = clock;
    }

    public JwtService(String secret, String secretFile, boolean secretRequired, Duration ttl, Duration renewAfter,
                      Clock clock) {
        this(secret, secretFile, secretRequired, ttl, renewAfter, max(DEFAULT_MAX_SESSION_AGE, ttl), clock);
    }

    public JwtService(String secret, Duration ttl, Duration renewAfter, Duration maxSessionAge, Clock clock) {
        this(secret, null, false, ttl, renewAfter, maxSessionAge, clock);
    }

    public JwtService(String secret, Duration ttl, Duration renewAfter, Clock clock) {
        this(secret, null, false, ttl, renewAfter, clock);
    }

    private static Duration max(Duration a, Duration b) {
        return a.compareTo(b) >= 0 ? a : b;
    }

    public JwtService(String secret, Duration ttl, Clock clock) {
        this(secret, ttl, ttl.compareTo(DEFAULT_RENEW_AFTER) > 0 ? DEFAULT_RENEW_AFTER : Duration.ZERO, clock);
    }

    public Duration ttl() {
        return ttl;
    }

    public Duration maxSessionAge() {
        return maxSessionAge;
    }

    /** Ouvre une nouvelle session (identifiant aléatoire). */
    public String generate(String userId, String email) {
        return issue(userId, email, UUID.randomUUID().toString()).token();
    }

    /** Jeton d'une session qui commence maintenant. */
    public IssuedToken issue(String userId, String email, String sessionId) {
        return issue(userId, email, sessionId, Instant.now(clock));
    }

    /** Fin absolue d'une session ouverte à {@code startedAt}, quels que soient ses renouvellements. */
    public Instant absoluteExpiry(Instant startedAt) {
        return startedAt.plus(maxSessionAge);
    }

    /**
     * Jeton d'une session ouverte à {@code startedAt} (renouvellement) : expiration = {@code ttl} après maintenant,
     * sans dépasser la fin absolue de la session.
     */
    public IssuedToken issue(String userId, String email, String sessionId, Instant startedAt) {
        Instant now = Instant.now(clock);
        Instant sliding = now.plus(ttl);
        Instant absolute = absoluteExpiry(startedAt);
        Instant expiresAt = sliding.isBefore(absolute) ? sliding : absolute;
        String token = Jwts.builder()
                .subject(userId)
                .claim("email", email)
                .claim("sid", sessionId)
                .claim(SESSION_START_CLAIM, startedAt.toEpochMilli())
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt))
                .signWith(key)
                .compact();
        return new IssuedToken(token, expiresAt, sessionId);
    }

    /** Retourne l'identifiant utilisateur si le jeton est valide. */
    public Optional<String> verify(String token) {
        return parse(token).map(Session::userId);
    }

    /**
     * Vérifie signature, expiration et durée maximale de la session ; vide si le jeton est invalide, sans sujet
     * ou si la session a dépassé {@code maxSessionAge} (par exemple après réduction de JWT_MAX_SESSION_AGE).
     */
    public Optional<Session> parse(String token) {
        try {
            Instant now = Instant.now(clock);
            Claims claims = Jwts.parser().verifyWith(key).clock(() -> Date.from(now))
                    .build().parseSignedClaims(token).getPayload();
            String sid = claims.get("sid", String.class);
            if (claims.getSubject() == null || claims.getIssuedAt() == null || sid == null || sid.isBlank()) {
                return Optional.empty();
            }
            Instant issuedAt = claims.getIssuedAt().toInstant();
            Long started = claims.get(SESSION_START_CLAIM, Long.class);
            Instant startedAt = started != null ? Instant.ofEpochMilli(started) : issuedAt;
            if (!absoluteExpiry(startedAt).isAfter(now) || startedAt.isAfter(issuedAt.plusSeconds(1))) {
                return Optional.empty();
            }
            Instant expiresAt = claims.getExpiration() == null ? null : claims.getExpiration().toInstant();
            return Optional.of(new Session(claims.getSubject(), claims.get("email", String.class), issuedAt, sid,
                    startedAt, expiresAt));
        } catch (JwtException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /**
     * Nouveau jeton (même session, même début) si le jeton a été émis il y a plus de {@code renewAfter} et que
     * le renouvellement repousse son expiration ; vide sinon (notamment quand la fin absolue est atteinte).
     */
    public Optional<IssuedToken> renewIfStale(Session session) {
        Instant now = Instant.now(clock);
        if (session.issuedAt().plus(renewAfter).isAfter(now)) {
            return Optional.empty();
        }
        IssuedToken renewed = issue(session.userId(), session.email(), session.sessionId(), session.startedAt());
        // Claim exp à la seconde : comparaison à la seconde près.
        return session.expiresAt() != null
                && !renewed.expiresAt().truncatedTo(ChronoUnit.SECONDS).isAfter(session.expiresAt())
                ? Optional.empty()
                : Optional.of(renewed);
    }
}
