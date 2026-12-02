package com.learnai.auth;

/**
 * Adresse d'un client telle que vue par l'application ({@code getRemoteAddr()} : X-Forwarded-For écrit par Nginx)
 * et indicateur {@code shared} : Nginx a reçu la requête d'un proxy de confiance ({@code TRUSTED_PROXIES}) SANS
 * en-tête X-Forwarded-For, l'adresse est donc celle du proxy, commune à tous les visiteurs (en-tête
 * {@link ClientAddresses#SHARED_HEADER}). Les limites par IP en tiennent compte.
 */
public record ClientAddress(String ip, boolean shared) {

    public static ClientAddress of(String ip) {
        return new ClientAddress(ip, false);
    }
}
