package com.learnai.runner;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Corps de création du conteneur d'une exécution (API Docker Engine, POST /containers/create), PUR. Toutes les
 * limites de la story #248 : aucun réseau, système de fichiers en lecture seule, /tmp en tmpfs borné, utilisateur
 * 65534, processus, mémoire SANS swap, CPU, aucune capacité, pas de nouveaux privilèges, journal du moteur borné.
 * Le code est passé en ARGUMENT (aucun volume, aucun exec) ; l'environnement est ENTIÈREMENT fixé ici : aucune
 * variable du service (Mongo, JWT, Spring…) n'est transmise.
 */
public final class ContainerSpec {
    public static final String NAME_PREFIX = "learnai-run-";
    public static final String LABEL = "learnai.python-runner";
    /** Environnement complet du conteneur (en plus des variables de l'image python). */
    public static final List<String> ENVIRONMENT = List.of(
            "PATH=/usr/local/bin:/usr/bin:/bin",
            "HOME=/tmp",
            "LANG=C.UTF-8",
            "PYTHONDONTWRITEBYTECODE=1",
            "PYTHONUNBUFFERED=1",
            "MPLCONFIGDIR=/tmp",
            "OMP_NUM_THREADS=1",
            "OPENBLAS_NUM_THREADS=1",
            "MKL_NUM_THREADS=1");

    private ContainerSpec() {
    }

    public static String newName() {
        return NAME_PREFIX + UUID.randomUUID();
    }

    /** Story #251 : point d'entrée du harnais de validation (seul autre Entrypoint admis par le proxy). */
    public static final List<String> VALIDATION_ENTRYPOINT = List.of("python3", "-I", "-B", "/opt/learnai/validate.py");

    /**
     * Story #251 : conteneur d'une VALIDATION : même isolation que {@link #body}, point d'entrée
     * {@link #VALIDATION_ENTRYPOINT}, charge JSON en argument, entrée standard ouverte à usage unique (jeton).
     */
    public static Map<String, Object> validationBody(RunnerProperties p, String payload) {
        Map<String, Object> body = body(p, payload);
        body.put("Entrypoint", VALIDATION_ENTRYPOINT);
        body.put("OpenStdin", true);
        body.put("StdinOnce", true);
        body.put("AttachStdin", true);
        return body;
    }

    public static Map<String, Object> body(RunnerProperties p, String code) {
        Map<String, Object> host = new LinkedHashMap<>();
        host.put("NetworkMode", "none");
        host.put("ReadonlyRootfs", true);
        host.put("Tmpfs", Map.of("/tmp", "rw,noexec,nosuid,nodev,size=" + p.tmpfsSize()));
        host.put("Memory", p.memoryBytes());
        host.put("MemorySwap", p.memoryBytes());
        host.put("NanoCpus", p.nanoCpus());
        host.put("PidsLimit", p.pidsLimit());
        host.put("CapDrop", List.of("ALL"));
        host.put("SecurityOpt", List.of("no-new-privileges"));
        host.put("Privileged", false);
        host.put("IpcMode", "private");
        host.put("AutoRemove", false);
        host.put("RestartPolicy", Map.of("Name", "no"));
        host.put("LogConfig", Map.of("Type", "json-file", "Config", Map.of("max-size", "1m", "max-file", "1")));

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("Image", p.image());
        body.put("Cmd", List.of(code));
        body.put("User", p.user());
        body.put("WorkingDir", "/tmp");
        body.put("Hostname", "runner");
        body.put("Env", ENVIRONMENT);
        body.put("NetworkDisabled", true);
        body.put("Tty", false);
        body.put("OpenStdin", false);
        body.put("AttachStdin", false);
        body.put("Labels", Map.of(LABEL, "1"));
        body.put("HostConfig", host);
        return body;
    }
}
