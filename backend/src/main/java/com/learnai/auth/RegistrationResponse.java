package com.learnai.auth;

/**
 * Réponse d'inscription : le compte est créé mais inactif tant que l'email n'est pas confirmé
 * (aucune session ouverte). {@code verificationEmailSent} = false si le serveur SMTP a échoué
 * (l'utilisateur peut redemander un lien).
 */
public record RegistrationResponse(String email, boolean verificationRequired, boolean verificationEmailSent) {
}
