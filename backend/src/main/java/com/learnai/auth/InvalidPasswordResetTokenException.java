package com.learnai.auth;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/** Lien de réinitialisation du mot de passe inconnu, déjà utilisé ou expiré (400). */
public class InvalidPasswordResetTokenException extends CodedException {

    public InvalidPasswordResetTokenException() {
        super(ErrorCode.AUTH_RESET_TOKEN_INVALID);
    }
}
