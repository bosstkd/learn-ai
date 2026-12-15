package com.learnai.exercise;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;
import com.learnai.error.FieldErrors;

/**
 * Story #249 : saisie des tests cachés refusée : 400 {@code EXERCISE_HIDDEN_TESTS_INVALID} (erreurs par champ) ou
 * 409 {@code EXERCISE_HIDDEN_TESTS_STALE} (liste modifiée depuis sa lecture).
 */
public class HiddenTestsAdminException extends CodedException {

    private final int status;

    public HiddenTestsAdminException(int status, ErrorCode code, FieldErrors errors) {
        super(code, errors);
        this.status = status;
    }

    public int status() {
        return status;
    }
}
