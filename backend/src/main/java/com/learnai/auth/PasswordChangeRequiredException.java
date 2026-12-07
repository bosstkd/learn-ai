package com.learnai.auth;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/**
 * Identifiants corrects mais mot de passe antérieur à la règle actuelle ({@link PasswordPolicy}, par exemple
 * 10 ou 11 caractères) : aucune session n'est ouverte tant qu'il n'est pas changé (403,
 * {@code POST /api/auth/change-password}).
 */
public class PasswordChangeRequiredException extends CodedException {

    public PasswordChangeRequiredException() {
        super(ErrorCode.AUTH_PASSWORD_CHANGE_REQUIRED);
    }
}
