package com.learnai.support;

import com.learnai.auth.SessionCookies;
import jakarta.servlet.http.Cookie;
import org.springframework.test.web.servlet.MvcResult;

/** Lecture/envoi du cookie de session (JWT HttpOnly) dans les tests MockMvc. */
public final class Sessions {

    private Sessions() {
    }

    /** JWT posé par la réponse (connexion, inscription, renouvellement), ou null. */
    public static String token(MvcResult result) {
        Cookie cookie = result.getResponse().getCookie(SessionCookies.NAME);
        return cookie == null || cookie.getValue().isEmpty() ? null : cookie.getValue();
    }

    public static Cookie cookie(String token) {
        return new Cookie(SessionCookies.NAME, token);
    }
}
