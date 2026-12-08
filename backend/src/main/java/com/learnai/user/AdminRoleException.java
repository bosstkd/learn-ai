package com.learnai.user;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/**
 * Gestion des administrateurs refusée (story #103) : {@code status} = 404 (compte ou administrateur inconnu) ou 409
 * (propriétaire {@code ADMIN_EMAILS}, ou son propre rôle).
 */
public class AdminRoleException extends CodedException {

    public static final String NO_ACCOUNT = ErrorCode.ADMIN_NO_ACCOUNT.message();
    public static final String NOT_ADMIN = ErrorCode.ADMIN_NOT_ADMIN.message();
    public static final String OWNER = ErrorCode.ADMIN_OWNER.message();
    public static final String SELF = ErrorCode.ADMIN_SELF.message();

    private final int status;

    public AdminRoleException(int status, ErrorCode code) {
        super(code);
        this.status = status;
    }

    public int status() {
        return status;
    }
}
