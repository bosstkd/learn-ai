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
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/**
 * « Appareil de confiance » (device cookie, recommandation OWASP contre la force brute répartie) : après une
 * connexion réussie, le navigateur reçoit le cookie HttpOnly {@value #COOKIE_NAME} =
 * {@code idAppareil.émisÀ(epoch s).HMAC(clé, email|idAppareil|émisÀ)}, valable {@code LOGIN_TRUSTED_DEVICE_TTL}
 * (P90D ; PT0S = fonction désactivée). Clé = {@link JwtService#derivedKey}({@value #KEY_PURPOSE}).
 *
 * <p>Une tentative de connexion présentant ce cookie pour l'email saisi n'est soumise qu'au compteur de
 * l'appareil ({@link LoginAttemptService#deviceKey}) : ni au blocage de l'adresse IP (proxy ou NAT partagé), ni
 * au blocage du compte sous attaque répartie. Le cookie seul ne donne aucun accès : le mot de passe reste exigé.
 * Un seul compte de confiance par navigateur (la dernière connexion réussie remplace le cookie).
 */
@Component
public class TrustedDevices {

    public static final String COOKIE_NAME = "LEARNAI_DEVICE";
    static final String KEY_PURPOSE = "login-trusted-device";
    private static final Pattern DEVICE_ID = Pattern.compile("[A-Za-z0-9_-]{16,64}");

    private final SessionCookies sessionCookies;
    private final Clock clock;
    private final Duration ttl;
    private final byte[] key;
    private final SecureRandom random = new SecureRandom();

    public TrustedDevices(JwtService jwtService, SessionCookies sessionCookies, Clock clock,
                          @Value("${app.login.trusted-device-ttl:P90D}") Duration ttl) {
        if (ttl.isNegative()) {
            throw new IllegalStateException("LOGIN_TRUSTED_DEVICE_TTL must not be negative.");
        }
        this.sessionCookies = sessionCookies;
        this.clock = clock;
        this.ttl = ttl;
        this.key = jwtService.derivedKey(KEY_PURPOSE);
    }

    public boolean enabled() {
        return !ttl.isZero();
    }

    /** Identifiant de l'appareil si la requête porte un cookie valide (signé pour cet email, non expiré). */
    public Optional<String> recognise(HttpServletRequest request, String email) {
        return enabled() ? verify(read(request), email) : Optional.empty();
    }

    /** Connexion réussie : (re)pose le cookie pour cet email, en gardant l'identifiant de l'appareil s'il est connu. */
    public void remember(String email, HttpServletRequest request, HttpServletResponse response) {
        if (!enabled()) {
            return;
        }
        String deviceId = deviceIdOf(read(request)).orElseGet(this::newDeviceId);
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(COOKIE_NAME, issue(email, deviceId))
                .httpOnly(true)
                .secure(sessionCookies.secure(request))
                .sameSite("Strict")
                .path(sessionCookies.path())
                .maxAge(ttl)
                .build()
                .toString());
    }

    /** Valeur du cookie d'un appareil pour cet email, émise maintenant. */
    String issue(String email, String deviceId) {
        long issuedAt = Instant.now(clock).getEpochSecond();
        return deviceId + "." + issuedAt + "." + sign(email, deviceId, issuedAt);
    }

    Optional<String> verify(String value, String email) {
        if (value == null || email == null) {
            return Optional.empty();
        }
        String[] parts = value.split("\\.", -1);
        if (parts.length != 3 || !DEVICE_ID.matcher(parts[0]).matches()) {
            return Optional.empty();
        }
        long issuedAt;
        try {
            issuedAt = Long.parseLong(parts[1]);
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
        byte[] expected = sign(email, parts[0], issuedAt).getBytes(StandardCharsets.US_ASCII);
        if (!MessageDigest.isEqual(expected, parts[2].getBytes(StandardCharsets.US_ASCII))) {
            return Optional.empty();
        }
        Instant now = Instant.now(clock);
        Instant issued = Instant.ofEpochSecond(issuedAt);
        if (!issued.plus(ttl).isAfter(now) || issued.isAfter(now.plusSeconds(60))) {
            return Optional.empty();
        }
        return Optional.of(parts[0]);
    }

    private static Optional<String> deviceIdOf(String value) {
        if (value == null) {
            return Optional.empty();
        }
        String id = value.split("\\.", -1)[0];
        return DEVICE_ID.matcher(id).matches() ? Optional.of(id) : Optional.empty();
    }

    private String newDeviceId() {
        byte[] bytes = new byte[18];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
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

    private String sign(String email, String deviceId, long issuedAt) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            byte[] digest = mac.doFinal((email + "|" + deviceId + "|" + issuedAt).getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
