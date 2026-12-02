package com.learnai.auth;

/**
 * Réponse d'inscription : le compte est créé mais inactif tant que l'email n'est pas confirmé
 * (aucune session ouverte). {@code verificationEmailSent} = l'email est en file d'envoi (envoyé en arrière-plan,
 * avec nouvelles tentatives si le serveur SMTP échoue) ; false seulement si la mise en file a échoué
 * (l'utilisateur peut redemander un lien).
 */
public record RegistrationResponse(String email, boolean verificationRequired, boolean verificationEmailSent) {
}
