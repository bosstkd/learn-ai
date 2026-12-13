package com.learnai.mail;

/** Nature d'un email de la file d'envoi (détermine le gabarit utilisé à l'envoi). */
public enum EmailKind {
    /** Lien de confirmation d'adresse ({@link VerificationMailer#sendVerification}). */
    VERIFICATION,
    /** Avis « un compte existe déjà » ({@link VerificationMailer#sendAccountExists}). */
    ACCOUNT_EXISTS,
    /** Lien de réinitialisation du mot de passe ({@link VerificationMailer#sendPasswordReset}). */
    PASSWORD_RESET,
    /**
     * Story #32 : rappel quotidien de révision des flashcards ({@link VerificationMailer#sendReviewReminder}) :
     * {@code link} = page de révision, {@code count} = cartes dues.
     */
    REVIEW_REMINDER,
    /** Alerte à l'exploitant ({@link VerificationMailer#sendOperatorAlert}) : {@code link} porte le texte. */
    OPERATOR_ALERT
}
