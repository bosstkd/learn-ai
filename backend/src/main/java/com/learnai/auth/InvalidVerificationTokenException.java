package com.learnai.auth;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/** Lien de vérification inconnu, déjà utilisé ou expiré. */
public class InvalidVerificationTokenException extends CodedException {

    public InvalidVerificationTokenException() {
        super(ErrorCode.AUTH_VERIFICATION_TOKEN_INVALID);
    }
}
