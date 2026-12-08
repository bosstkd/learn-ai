package com.learnai.auth;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/** Preuve de travail d'inscription absente, invalide, expirée ou déjà utilisée : 400. */
public class InvalidRegistrationProofException extends CodedException {

    public static final String MESSAGE = ErrorCode.AUTH_REGISTRATION_PROOF_INVALID.message();

    public InvalidRegistrationProofException() {
        super(ErrorCode.AUTH_REGISTRATION_PROOF_INVALID);
    }
}
