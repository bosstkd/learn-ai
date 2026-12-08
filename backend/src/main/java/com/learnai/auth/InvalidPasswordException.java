package com.learnai.auth;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;
import com.learnai.error.FieldErrors;

/** Mot de passe refusé (400) ; {@code field} = champ concerné dans {@code ApiError.errors}. */
public class InvalidPasswordException extends CodedException {

    private final String field;

    public InvalidPasswordException(ErrorCode detail) {
        this("password", detail);
    }

    /** 400 : {@code password} (inscription) => « Invalid registration data. », sinon « Invalid password. ». */
    public InvalidPasswordException(String field, ErrorCode detail) {
        super("password".equals(field) ? ErrorCode.AUTH_INVALID_REGISTRATION : ErrorCode.AUTH_INVALID_PASSWORD,
                FieldErrors.of(field, detail));
        this.field = field;
    }

    public String getField() {
        return field;
    }
}
