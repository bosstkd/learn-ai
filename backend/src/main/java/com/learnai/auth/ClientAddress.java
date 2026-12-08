package com.learnai.auth;

/**
 * Adresse d'un client telle que vue par l'application ({@code getRemoteAddr()} : X-Forwarded-For écrit par Nginx)
 * et indicateur {@code shared} : Nginx a reçu la requête d'un proxy de confiance ({@code TRUSTED_PROXIES}) SANS
 * en-tête X-Forwarded-For, l'adresse est donc celle du proxy, commune à tous les visiteurs (en-tête
 * {@link ClientAddresses#SHARED_HEADER} portant le secret partagé avec Nginx). {@code visitor} : identifiant du
 * navigateur (cookie signé {@link VisitorCookies#COOKIE_NAME}), lu seulement pour une adresse partagée, null sinon
 * ou si le cookie est absent/invalide ou pas encore mûr ({@code VISITOR_COOKIE_MATURITY}). {@code newVisitor}
 * (story #105) : cookie valide mais pas encore mûr (nouveau visiteur, ou client qui jette ses cookies). Les limites
 * par adresse en tiennent compte ({@link #addressKey()}).
 */
public record ClientAddress(String ip, boolean shared, String visitor, boolean newVisitor) {

    /** Valeur de {@link #addressKey()} pour les requêtes sans cookie visiteur derrière une adresse partagée. */
    static final String NO_VISITOR = "none";
    /**
     * Valeur de {@link #addressKey()} pour les cookies valides pas encore mûrs (story #105) : compteur commun des
     * NOUVEAUX visiteurs, distinct de celui des requêtes sans cookie (scripts) et doté de sa propre limite
     * ({@code REGISTER_NEW_VISITORS_MAX_ATTEMPTS}). Un identifiant de cookie (22 caractères au moins) ne peut pas
     * valoir « new ».
     */
    static final String NEW_VISITOR = "new";

    public ClientAddress {
        if (visitor != null && newVisitor) {
            throw new IllegalArgumentException("A recognised visitor is not a new visitor.");
        }
    }

    public ClientAddress(String ip, boolean shared, String visitor) {
        this(ip, shared, visitor, false);
    }

    public ClientAddress(String ip, boolean shared) {
        this(ip, shared, null);
    }

    public static ClientAddress of(String ip) {
        return new ClientAddress(ip, false);
    }

    /**
     * Clé des compteurs « par adresse » : l'IP ; derrière une adresse partagée, l'IP + le navigateur
     * ({@code ip|v|<visiteur>} pour un cookie mûr, {@code ip|v|new} pour tous les cookies valides pas encore mûrs,
     * {@code ip|v|none} pour les requêtes sans cookie valide) : les visiteurs d'un même proxy ne se bloquent plus
     * entre eux, un cookie neuf ne donne pas une limite neuve, et les nouveaux visiteurs ne partagent plus la limite
     * des scripts sans cookie.
     */
    public String addressKey() {
        if (!shared) {
            return ip;
        }
        return ip + "|v|" + (visitor != null ? visitor : newVisitor ? NEW_VISITOR : NO_VISITOR);
    }
}
