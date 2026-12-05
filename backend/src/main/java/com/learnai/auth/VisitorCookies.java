package com.learnai.auth;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/**
 * Identifiant de NAVIGATEUR pour distinguer les visiteurs qui partagent une même adresse (proxy de confiance sans
 * X-Forwarded-For, {@link ClientAddress#shared()}) : cookie HttpOnly {@value #COOKIE_NAME} =
 * {@code id.émisÀ.HMAC(clé, id.émisÀ)} (émisÀ = secondes epoch ; clé {@link JwtService#derivedKey}({@value
 * #KEY_PURPOSE})), posé par {@link VisitorCookieFilter} sur les réponses {@code /api/auth/**} d'une adresse
 * partagée qui n'en ont pas, valable {@code VISITOR_COOKIE_TTL} (P365D). Il ne donne aucun droit : il sert
 * seulement de clé aux compteurs par adresse ({@link ClientAddress#addressKey()}).
 *
 * <p>MATURITÉ (story #97) : un cookie n'identifie le navigateur ({@link #recognise}) qu'une fois âgé d'au moins
 * {@code VISITOR_COOKIE_MATURITY} (PT10M ; PT0S = dès son émission). Avant, la requête compte dans le compteur
 * commun des NOUVEAUX visiteurs ({@code new}, story #105 : limite {@code REGISTER_NEW_VISITORS_MAX_ATTEMPTS},
 * distincte du compteur {@code none} des requêtes sans cookie) : un client qui jette ses cookies pour obtenir à
 * chaque fois une limite neuve n'y gagne rien, il partage la limite des nouveaux visiteurs. Un ancien cookie
 * ({@code id.HMAC}, sans date) n'est plus reconnu : il est remplacé.
 */
@Component
public class VisitorCookies {

    public static final String COOKIE_NAME = "LEARNAI_VISITOR";
    static final String KEY_PURPOSE = "visitor-cookie";
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{22,64}");
    private static final Pattern EPOCH = Pattern.compile("[0-9]{1,12}");

    private final SessionCookies sessionCookies;
    private final Duration ttl;
    private final Duration maturity;
    private final Clock clock;
    private final byte[] key;
    private final SecureRandom random = new SecureRandom();

    /** Navigateur identifié par un cookie valide, émis à {@code issuedAt}. */
    public record Visitor(String id, Instant issuedAt) {
    }

    @Autowired
    public VisitorCookies(JwtService jwtService, SessionCookies sessionCookies,
                          @Value("${app.client.visitor-cookie-ttl:P365D}") Duration ttl,
                          @Value("${app.client.visitor-cookie-maturity:PT10M}") Duration maturity, Clock clock) {
        if (ttl.isNegative() || ttl.isZero()) {
            throw new IllegalStateException("VISITOR_COOKIE_TTL must be positive.");
        }
        if (maturity.isNegative() || maturity.compareTo(ttl) >= 0) {
            throw new IllegalStateException("VISITOR_COOKIE_MATURITY must be >= 0 and shorter than VISITOR_COOKIE_TTL.");
        }
        this.sessionCookies = sessionCookies;
        this.ttl = ttl;
        this.maturity = maturity;
        this.clock = clock;
        this.key = jwtService.derivedKey(KEY_PURPOSE);
    }

    /**
     * Identifiant du navigateur si la requête porte un cookie valide (signature vérifiée) ET mûr (émis depuis au
     * moins {@code VISITOR_COOKIE_MATURITY}) ; vide sinon.
     */
    public Optional<String> recognise(HttpServletRequest request) {
        return present(request).filter(this::mature).map(Visitor::id);
    }

    /** Cookie valide quel que soit son âge (le filtre n'en pose pas un autre). */
    public Optional<Visitor> present(HttpServletRequest request) {
        return verify(read(request));
    }

    /** Le cookie est-il assez ancien pour avoir sa propre limite ? */
    public boolean mature(Visitor visitor) {
        return !visitor.issuedAt().plus(maturity).isAfter(clock.instant());
    }

    /** Pose un nouveau cookie visiteur. */
    public void issue(HttpServletRequest request, HttpServletResponse response) {
        byte[] bytes = new byte[18];
        random.nextBytes(bytes);
        String id = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(COOKIE_NAME, value(id, clock.instant()))
                .httpOnly(true)
                .secure(sessionCookies.secure(request))
                .sameSite("Strict")
                .path(sessionCookies.path())
                .maxAge(ttl)
                .build()
                .toString());
    }

    /** Valeur signée du cookie pour cet identifiant émis à cet instant. */
    String value(String id, Instant issuedAt) {
        String payload = id + "." + issuedAt.getEpochSecond();
        return payload + "." + sign(payload);
    }

    Optional<Visitor> verify(String value) {
        if (value == null) {
            return Optional.empty();
        }
        String[] parts = value.split("\\.", -1);
        if (parts.length != 3 || !ID.matcher(parts[0]).matches() || !EPOCH.matcher(parts[1]).matches()) {
            return Optional.empty();
        }
        String payload = parts[0] + "." + parts[1];
        if (!MessageDigest.isEqual(sign(payload).getBytes(StandardCharsets.US_ASCII),
                parts[2].getBytes(StandardCharsets.US_ASCII))) {
            return Optional.empty();
        }
        return Optional.of(new Visitor(parts[0], Instant.ofEpochSecond(Long.parseLong(parts[1]))));
    }

    private static String read(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (COOKIE_NAME.equals(cookie.getName()) && cookie.getValue() != null && !cookie.getValue().isBlank()) {
                return cookie.getValue();
            }
        }
        return null;
    }

    private String sign(String id) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(mac.doFinal(id.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
