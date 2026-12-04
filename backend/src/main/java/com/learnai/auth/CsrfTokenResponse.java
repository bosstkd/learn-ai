package com.learnai.auth;

/** Jeton CSRF à renvoyer dans l'en-tête {@code headerName} de toute requête POST/PUT/PATCH/DELETE. */
public record CsrfTokenResponse(String headerName, String token) {
}
