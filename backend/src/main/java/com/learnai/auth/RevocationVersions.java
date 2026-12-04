package com.learnai.auth;

/**
 * Compteur de révocations partagé par toutes les instances du backend (stocké en base) : incrémenté APRÈS chaque
 * écriture dans {@code revoked_sessions} ; une instance qui voit une valeur différente de celle qu'elle connaît
 * vide son cache de révocations ({@link SessionService}).
 */
public interface RevocationVersions {

    /** Valeur actuelle (0 si jamais incrémentée). */
    long current();

    /** Incrémente atomiquement et renvoie la nouvelle valeur. */
    long bump();

    /** Compteur figé (une seule instance, tests unitaires). */
    RevocationVersions NONE = new RevocationVersions() {
        @Override
        public long current() {
            return 0;
        }

        @Override
        public long bump() {
            return 0;
        }
    };
}
