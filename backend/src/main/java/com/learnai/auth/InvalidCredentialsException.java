package com.learnai.auth;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/** Identifiants refusés. Le message ne précise jamais lequel des champs est faux. */
public class InvalidCredentialsException extends CodedException {

    public static final String MESSAGE = ErrorCode.AUTH_INVALID_CREDENTIALS.message();

    public InvalidCredentialsException() {
        super(ErrorCode.AUTH_INVALID_CREDENTIALS);
    }
}
