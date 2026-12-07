package com.learnai.auth;

import java.time.Instant;

/**
 * Corps des réponses de connexion/inscription. Le JWT n'y figure pas : il est posé dans le cookie
 * HttpOnly {@link SessionCookies#NAME}. {@code expiresAt} indique au front la fin de la session.
 */
public record AuthResponse(UserView user, Instant expiresAt) {

    /**
     * {@code admin} (story #102) : compte administrateur ({@code ADMIN_EMAILS}), affiche l'écran « Admin ».
     * {@code locale} (story #116) : langue de l'interface enregistrée sur le compte ({@code fr}|{@code en}), toujours
     * présente dans le JSON ({@code null} = jamais choisie) ; le front l'applique à la connexion.
     * {@code timeZone} (story #118) : fuseau IANA enregistré sur le compte ({@code null} = inconnu) : le front y
     * affiche dates et heures (formats Intl), sinon le fuseau du navigateur.
     */
    public record UserView(String id, String email, boolean admin, String locale, String timeZone) {

        public UserView(String id, String email) {
            this(id, email, false, null, null);
        }

        public UserView(String id, String email, boolean admin) {
            this(id, email, admin, null, null);
        }

        public UserView(String id, String email, boolean admin, String locale) {
            this(id, email, admin, locale, null);
        }
    }

    /** Résultat interne d'une authentification : jeton à poser en cookie + utilisateur. */
    public record Authenticated(JwtService.IssuedToken token, UserView user) {

        public AuthResponse body() {
            return new AuthResponse(user, token.expiresAt());
        }
    }
}
