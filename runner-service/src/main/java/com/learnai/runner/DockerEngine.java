package com.learnai.runner;

import java.time.Duration;
import java.util.Map;
import java.util.OptionalInt;

/**
 * Les SEULES opérations Docker du service (celles que le proxy du socket laisse passer) : create, start, wait, logs,
 * delete, et (story #251) l'attachement de l'entrée standard seule. Les conteneurs sont désignés par leur NOM « learnai-run-&lt;uuid&gt; ».
 */
public interface DockerEngine {
    void create(String name, Map<String, Object> body);

    void start(String name);

    /** Code de sortie, ou vide si le conteneur tourne encore après {@code timeout}. */
    OptionalInt await(String name, Duration timeout);

    DockerLogs.Captured logs(String name, int maxBytesPerStream);

    /**
     * Story #251 : attache l'ENTRÉE STANDARD seule d'un conteneur créé avec {@code OpenStdin}/{@code StdinOnce}
     * (avant start) ; {@link StdinStream#send} écrit les octets puis ferme l'entrée (fin de fichier pour le programme).
     */
    StdinStream attachStdin(String name);

    /** Entrée standard attachée d'un conteneur. */
    interface StdinStream extends AutoCloseable {
        /** Écrit ces octets puis ferme l'entrée standard. */
        void send(byte[] data);

        @Override
        void close();
    }

    /** Supprime (de force) ; false si le conteneur n'existait plus. Exception si la suppression échoue. */
    boolean remove(String name);

    /** Proxy joignable ET moteur Docker derrière lui. */
    boolean available();
}
