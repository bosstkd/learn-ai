package com.learnai.glossary;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;
import com.learnai.error.FieldErrors;

/**
 * Story #145 : saisie du glossaire en ligne refusée : 400 ({@code GLOSSARY_INVALID_TERM}, erreurs par champ) ou 409
 * (terme livré non supprimable).
 */
public class GlossaryAdminException extends CodedException {

    private final int status;

    public GlossaryAdminException(int status, ErrorCode code, FieldErrors errors) {
        super(code, errors);
        this.status = status;
    }

    public int status() {
        return status;
    }
}
