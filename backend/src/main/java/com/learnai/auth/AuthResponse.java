package com.learnai.auth;

import java.time.Instant;

/**
 * Corps des réponses de connexion/inscription. Le JWT n'y figure pas : il est posé dans le cookie
 * HttpOnly {@link SessionCookies#NAME}. {@code expiresAt} indique au front la fin de la session.
 */
public record AuthResponse(UserView user, Instant expiresAt) {

    /** {@code admin} (story #102) : compte administrateur ({@code ADMIN_EMAILS}), affiche l'écran « Admin ». */
    public record UserView(String id, String email, boolean admin) {

        public UserView(String id, String email) {
            this(id, email, false);
        }
    }

    /** Résultat interne d'une authentification : jeton à poser en cookie + utilisateur. */
    public record Authenticated(JwtService.IssuedToken token, UserView user) {

        public AuthResponse body() {
            return new AuthResponse(user, token.expiresAt());
        }
    }
}
