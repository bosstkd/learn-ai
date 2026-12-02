package com.learnai.auth;

/**
 * Client d'une tentative de connexion (ou de changement de mot de passe) : adresse IP ({@code getRemoteAddr()},
 * X-Forwarded-For écrasé par Nginx) et identifiant de l'appareil de confiance reconnu pour l'email saisi
 * ({@link TrustedDevices}), null si aucun.
 */
public record LoginClient(String ip, String trustedDevice) {

    public static LoginClient fromIp(String ip) {
        return new LoginClient(ip, null);
    }

    public boolean trusted() {
        return trustedDevice != null;
    }
}
