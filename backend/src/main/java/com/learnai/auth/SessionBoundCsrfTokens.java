package com.learnai.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.DefaultCsrfToken;
import org.springframework.stereotype.Component;

/**
 * Jeton CSRF « double submit » <b>signé et lié à la session</b> (recommandation OWASP) : valeur
 * {@code aléa.HMAC(clé, liaison|aléa)}, où la liaison est l'identifiant de session ({@code sid} du cookie de
 * session valide) ou {@value #ANONYMOUS} sans session. Clé = {@link JwtService#derivedKey}({@value #KEY_PURPOSE}),
 * commune à toutes les instances.
 *
 * <p>Le cookie lisible {@code XSRF-TOKEN} (SameSite=Strict, chemin/Secure de la session) reste recopié par le front
 * dans l'en-tête {@code X-XSRF-TOKEN}. Un jeton dont la signature ne correspond pas à la session courante est
 * ignoré comme s'il était absent : un nouveau jeton est posé dans la réponse et la requête qui modifie l'état est
 * refusée (403 {@code X-CSRF-Rejected}, le front rejoue une fois). Ainsi un cookie {@code XSRF-TOKEN} écrit par un
 * sous-domaine compromis (« cookie tossing ») ne vaut rien pour une session qu'il ne connaît pas.
 *
 * <p>Toute ouverture de session appelle {@link #rotate} (nouveau jeton lié à la nouvelle session). Après une
 * déconnexion, le jeton de l'ancienne session n'est plus valable : la requête suivante qui modifie l'état est
 * refusée une fois (nouveau cookie anonyme dans la réponse) puis rejouée par le front.
 */
@Component
public class SessionBoundCsrfTokens implements CsrfTokenRepository {

    public static final String HEADER_NAME = "X-XSRF-TOKEN";
    public static final String PARAMETER_NAME = "_csrf";
    static final String ANONYMOUS = "anonymous";
    static final String KEY_PURPOSE = "csrf-token";
    private static final int RANDOM_BYTES = 18;

    private final CookieCsrfTokenRepository cookies;
    private final JwtService jwtService;
    private final SessionCookies sessionCookies;
    private final byte[] key;
    private final SecureRandom random = new SecureRandom();

    public SessionBoundCsrfTokens(JwtService jwtService, SessionCookies sessionCookies) {
        this.jwtService = jwtService;
        this.sessionCookies = sessionCookies;
        this.key = jwtService.derivedKey(KEY_PURPOSE);
        this.cookies = CookieCsrfTokenRepository.withHttpOnlyFalse();
        cookies.setCookiePath(sessionCookies.path());
        Boolean forcedSecure = sessionCookies.forcedSecure();
        cookies.setCookieCustomizer(cookie -> {
            cookie.sameSite("Strict");
            if (forcedSecure != null) {
                cookie.secure(forcedSecure);
            }
        });
    }

    @Override
    public CsrfToken generateToken(HttpServletRequest request) {
        return tokenFor(bindingOf(request));
    }

    @Override
    public void saveToken(CsrfToken token, HttpServletRequest request, HttpServletResponse response) {
        cookies.saveToken(token, request, response);
    }

    /** Jeton du cookie s'il est signé pour la session de la requête, sinon null (=> nouveau jeton). */
    @Override
    public CsrfToken loadToken(HttpServletRequest request) {
        CsrfToken token = cookies.loadToken(request);
        if (token == null || !isValid(token.getToken(), bindingOf(request))) {
            return null;
        }
        return new DefaultCsrfToken(HEADER_NAME, PARAMETER_NAME, token.getToken());
    }

    /**
     * Session ouverte ({@code sessionId}) ou fermée (null) par cette réponse : pose un jeton lié à la nouvelle
     * situation (le dernier Set-Cookie l'emporte sur celui éventuellement posé par le filtre CSRF).
     */
    public CsrfToken rotate(String sessionId, HttpServletRequest request, HttpServletResponse response) {
        CsrfToken token = tokenFor(sessionId == null ? ANONYMOUS : sessionId);
        cookies.saveToken(token, request, response);
        return token;
    }

    /** Vrai si {@code value} est un jeton signé pour cette liaison (sid ou {@value #ANONYMOUS}). */
    boolean isValid(String value, String binding) {
        if (value == null) {
            return false;
        }
        int dot = value.indexOf('.');
        if (dot <= 0 || dot != value.lastIndexOf('.')) {
            return false;
        }
        String nonce = value.substring(0, dot);
        byte[] expected = sign(binding, nonce).getBytes(StandardCharsets.US_ASCII);
        byte[] actual = value.substring(dot + 1).getBytes(StandardCharsets.US_ASCII);
        return MessageDigest.isEqual(expected, actual);
    }

    CsrfToken tokenFor(String binding) {
        byte[] bytes = new byte[RANDOM_BYTES];
        random.nextBytes(bytes);
        String nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        return new DefaultCsrfToken(HEADER_NAME, PARAMETER_NAME, nonce + "." + sign(binding, nonce));
    }

    /** sid de la session valide portée par la requête (signature et expiration, pas la révocation), sinon anonyme. */
    String bindingOf(HttpServletRequest request) {
        String session = sessionCookies.read(request);
        if (session == null) {
            return ANONYMOUS;
        }
        return jwtService.parse(session).map(JwtService.Session::sessionId)
                .filter(sid -> sid != null && !sid.isBlank())
                .orElse(ANONYMOUS);
    }

    private String sign(String binding, String nonce) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            byte[] digest = mac.doFinal((binding + "|" + nonce).getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
