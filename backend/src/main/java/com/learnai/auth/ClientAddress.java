package com.learnai.auth;

/**
 * Adresse d'un client telle que vue par l'application ({@code getRemoteAddr()} : X-Forwarded-For écrit par Nginx)
 * et indicateur {@code shared} : Nginx a reçu la requête d'un proxy de confiance ({@code TRUSTED_PROXIES}) SANS
 * en-tête X-Forwarded-For, l'adresse est donc celle du proxy, commune à tous les visiteurs (en-tête
 * {@link ClientAddresses#SHARED_HEADER} portant le secret partagé avec Nginx). {@code visitor} : identifiant du
 * navigateur (cookie signé {@link VisitorCookies#COOKIE_NAME}), lu seulement pour une adresse partagée, null sinon
 * ou si le cookie est absent/invalide ou pas encore mûr ({@code VISITOR_COOKIE_MATURITY}). Les limites par adresse en tiennent compte ({@link #addressKey()}).
 */
public record ClientAddress(String ip, boolean shared, String visitor) {

    /** Valeur de {@link #addressKey()} pour les requêtes sans cookie visiteur derrière une adresse partagée. */
    static final String NO_VISITOR = "none";

    public ClientAddress(String ip, boolean shared) {
        this(ip, shared, null);
    }

    public static ClientAddress of(String ip) {
        return new ClientAddress(ip, false);
    }

    /**
     * Clé des compteurs « par adresse » : l'IP ; derrière une adresse partagée, l'IP + le navigateur
     * ({@code ip|v|<visiteur>}, ou {@code ip|v|none} pour toutes les requêtes sans cookie valide ET mûr, scripts et
     * clients qui jettent leurs cookies compris) : les visiteurs d'un même proxy ne se bloquent plus entre eux, et
     * un cookie neuf ne donne pas une limite neuve.
     */
    public String addressKey() {
        return shared ? ip + "|v|" + (visitor == null ? NO_VISITOR : visitor) : ip;
    }
}
