package com.learnai.auth;

/**
 * Client d'une tentative de connexion (ou de changement de mot de passe) : adresse IP ({@code getRemoteAddr()},
 * X-Forwarded-For écrasé par Nginx ; derrière une adresse partagée : IP + navigateur, {@link ClientAddress#addressKey()},
 * de sorte que le blocage du couple email + adresse ne touche que ce navigateur) et identifiant de l'appareil de confiance reconnu pour l'email saisi
 * ({@link TrustedDevices}), null si aucun. {@code sharedAddress} : adresse commune à tous les visiteurs (proxy de
 * confiance sans X-Forwarded-For, {@link ClientAddress#shared()}) : le blocage par adresse ne s'applique pas
 * (il bloquerait tout le monde) ; les blocages par compte restent actifs.
 */
public record LoginClient(String ip, String trustedDevice, boolean sharedAddress) {

    public LoginClient(String ip, String trustedDevice) {
        this(ip, trustedDevice, false);
    }

    public static LoginClient fromIp(String ip) {
        return new LoginClient(ip, null);
    }

    public boolean trusted() {
        return trustedDevice != null;
    }
}
