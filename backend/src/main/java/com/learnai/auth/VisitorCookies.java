package com.learnai.auth;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/**
 * Identifiant de NAVIGATEUR pour distinguer les visiteurs qui partagent une même adresse (proxy de confiance sans
 * X-Forwarded-For, {@link ClientAddress#shared()}) : cookie HttpOnly {@value #COOKIE_NAME} =
 * {@code id.HMAC(clé, id)} (clé {@link JwtService#derivedKey}({@value #KEY_PURPOSE})), posé par
 * {@link VisitorCookieFilter} sur les réponses {@code /api/auth/**} d'une adresse partagée qui n'en ont pas,
 * valable {@code VISITOR_COOKIE_TTL} (P365D). Il ne donne aucun droit : il sert seulement de clé aux compteurs
 * par adresse ({@link ClientAddress#addressKey()}). Un client qui le jette retombe dans le compteur commun
 * {@code none} ; les plafonds globaux (limite partagée d'inscription, blocage du compte toutes adresses) restent.
 */
@Component
public class VisitorCookies {

    public static final String COOKIE_NAME = "LEARNAI_VISITOR";
    static final String KEY_PURPOSE = "visitor-cookie";
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{22,64}");

    private final SessionCookies sessionCookies;
    private final Duration ttl;
    private final byte[] key;
    private final SecureRandom random = new SecureRandom();

    public VisitorCookies(JwtService jwtService, SessionCookies sessionCookies,
                          @Value("${app.client.visitor-cookie-ttl:P365D}") Duration ttl) {
        if (ttl.isNegative() || ttl.isZero()) {
            throw new IllegalStateException("VISITOR_COOKIE_TTL must be positive.");
        }
        this.sessionCookies = sessionCookies;
        this.ttl = ttl;
        this.key = jwtService.derivedKey(KEY_PURPOSE);
    }

    /** Identifiant du navigateur si la requête porte un cookie valide (signature vérifiée). */
    public Optional<String> recognise(HttpServletRequest request) {
        return verify(read(request));
    }

    /** Pose un nouveau cookie visiteur. */
    public void issue(HttpServletRequest request, HttpServletResponse response) {
        byte[] bytes = new byte[18];
        random.nextBytes(bytes);
        String id = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(COOKIE_NAME, value(id))
                .httpOnly(true)
                .secure(sessionCookies.secure(request))
                .sameSite("Strict")
                .path(sessionCookies.path())
                .maxAge(ttl)
                .build()
                .toString());
    }

    /** Valeur signée du cookie pour cet identifiant. */
    String value(String id) {
        return id + "." + sign(id);
    }

    Optional<String> verify(String value) {
        if (value == null) {
            return Optional.empty();
        }
        String[] parts = value.split("\\.", -1);
        if (parts.length != 2 || !ID.matcher(parts[0]).matches()) {
            return Optional.empty();
        }
        return MessageDigest.isEqual(sign(parts[0]).getBytes(StandardCharsets.US_ASCII),
                parts[1].getBytes(StandardCharsets.US_ASCII)) ? Optional.of(parts[0]) : Optional.empty();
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
