package com.learnai.user;

/**
 * Gestion des administrateurs refusée (story #103) : {@code status} = 404 (compte ou administrateur inconnu) ou 409
 * (propriétaire {@code ADMIN_EMAILS}, ou son propre rôle).
 */
public class AdminRoleException extends RuntimeException {

    public static final String NO_ACCOUNT = "No account with this email.";
    public static final String NOT_ADMIN = "This account is not an administrator.";
    public static final String OWNER = "This administrator is set by ADMIN_EMAILS and cannot be removed here.";
    public static final String SELF = "You cannot remove your own administrator role.";

    private final int status;

    public AdminRoleException(int status, String message) {
        super(message);
        this.status = status;
    }

    public int status() {
        return status;
    }
}
