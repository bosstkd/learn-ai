package com.learnai.runner;

import java.time.Duration;
import java.util.Map;
import java.util.OptionalInt;

/**
 * Les SEULES opérations Docker du service (celles que le proxy du socket laisse passer) : create, start, wait, logs,
 * delete. Les conteneurs sont désignés par leur NOM « learnai-run-&lt;uuid&gt; ».
 */
public interface DockerEngine {
    void create(String name, Map<String, Object> body);

    void start(String name);

    /** Code de sortie, ou vide si le conteneur tourne encore après {@code timeout}. */
    OptionalInt await(String name, Duration timeout);

    DockerLogs.Captured logs(String name, int maxBytesPerStream);

    /** Supprime (de force) ; false si le conteneur n'existait plus. Exception si la suppression échoue. */
    boolean remove(String name);

    /** Proxy joignable ET moteur Docker derrière lui. */
    boolean available();
}
