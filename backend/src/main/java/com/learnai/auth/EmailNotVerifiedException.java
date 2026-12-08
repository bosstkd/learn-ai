package com.learnai.auth;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/** Identifiants corrects mais adresse email pas encore confirmée : connexion refusée (403). */
public class EmailNotVerifiedException extends CodedException {

    public EmailNotVerifiedException() {
        super(ErrorCode.AUTH_EMAIL_NOT_VERIFIED);
    }
}
