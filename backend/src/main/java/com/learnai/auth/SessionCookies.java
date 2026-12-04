package com.learnai.auth;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/**
 * Cookie de session portant le JWT : HttpOnly (illisible par JavaScript), SameSite=Strict
 * (jamais envoyé par un autre site ; en plus du jeton CSRF exigé par {@code SecurityConfig}), Secure si la requête arrive en HTTPS
 * (mode {@code auto}, en-têtes X-Forwarded-* pris en compte) ou si {@code COOKIE_SECURE=true}.
 */
@Component
public class SessionCookies {

    public static final String NAME = "LEARNAI_SESSION";
    /** En-tête (lisible par le front) donnant la nouvelle expiration de la session. */
    public static final String EXPIRES_HEADER = "X-Session-Expires";

    private final String secureMode;
    private final String path;
    private final Clock clock;

    public SessionCookies(@Value("${app.session.cookie-secure:auto}") String secureMode,
                          @Value("${app.session.cookie-path:/}") String path, Clock clock) {
        this.clock = clock;
        this.secureMode = secureMode.trim().toLowerCase();
        this.path = path;
    }

    /** Valeur du cookie de session reçu, ou null. */
    public String read(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (NAME.equals(cookie.getName()) && cookie.getValue() != null && !cookie.getValue().isBlank()) {
                return cookie.getValue();
            }
        }
        return null;
    }

    public void write(HttpServletRequest request, HttpServletResponse response, JwtService.IssuedToken token) {
        // Arrondi à la seconde supérieure : le cookie vit aussi longtemps que le jeton.
        long millis = Duration.between(Instant.now(clock), token.expiresAt()).toMillis();
        Duration maxAge = Duration.ofSeconds(Math.max(0, (millis + 999) / 1000));
        response.addHeader(HttpHeaders.SET_COOKIE, build(request, token.token(), maxAge));
        response.setHeader(EXPIRES_HEADER, token.expiresAt().toString());
    }

    public void clear(HttpServletRequest request, HttpServletResponse response) {
        response.addHeader(HttpHeaders.SET_COOKIE, build(request, "", Duration.ZERO));
    }

    /** Chemin des cookies de l'application ({@code SESSION_COOKIE_PATH}). */
    public String path() {
        return path;
    }

    /** {@code COOKIE_SECURE} forcé (true/false), ou null en mode auto (Secure si la requête arrive en HTTPS). */
    public Boolean forcedSecure() {
        return switch (secureMode) {
            case "true" -> Boolean.TRUE;
            case "false" -> Boolean.FALSE;
            default -> null;
        };
    }

    /** Attribut Secure des cookies de l'application pour cette requête ({@code COOKIE_SECURE}, sinon HTTPS). */
    public boolean secure(HttpServletRequest request) {
        Boolean forced = forcedSecure();
        return forced != null ? forced : request.isSecure();
    }

    private String build(HttpServletRequest request, String value, Duration maxAge) {
        return ResponseCookie.from(NAME, value)
                .httpOnly(true)
                .secure(secure(request))
                .sameSite("Strict")
                .path(path)
                .maxAge(maxAge)
                .build()
                .toString();
    }
}
