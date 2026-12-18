package com.learnai.runner;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Story #267 : moteur Docker SIMULÉ PAR DES PROCESSUS LOCAUX, pour exécuter la VRAIE chaîne de runner-service
 * (contrôleur, {@link PythonRunner}, corps {@link ContainerSpec}, ordre attach -> start -> envoi du jeton -> wait ->
 * logs -> delete) avec les VRAIS scripts de l'image {@code python-runner/run.py} et {@code validate.py}, là où
 * Docker est absent (DevPilot). Le point d'entrée du corps est respecté : {@code Entrypoint} absent = celui de
 * l'image ({@link #IMAGE_ENTRYPOINT}), chemins {@code /opt/learnai/} remplacés par le dossier {@code python-runner/}
 * du dépôt ; environnement = {@code Env} du corps SEULEMENT ; dossier de travail temporaire supprimé avec le
 * « conteneur ». AUCUNE isolation (réseau, mémoire, utilisateur) : celle-ci reste vérifiée par
 * {@link RealDockerIsolationTest} sous vrai Docker.
 */
class LocalProcessDockerEngine implements DockerEngine {
    /** ENTRYPOINT de python-runner/Dockerfile (vérifié par {@code LocalValidationChainTest}). */
    static final List<String> IMAGE_ENTRYPOINT = List.of("python3", "-I", "-B", "/opt/learnai/run.py");
    static final String IMAGE_DIR = "/opt/learnai/";

    private record Container(List<String> command, List<String> env, boolean openStdin, Path workdir,
                             Process[] process, Path stdout, Path stderr) {
    }

    private final Path scripts;
    private final String python;
    private final Map<String, Container> containers = new ConcurrentHashMap<>();
    final List<String> calls = java.util.Collections.synchronizedList(new ArrayList<>());
    final Set<String> removed = ConcurrentHashMap.newKeySet();

    LocalProcessDockerEngine(Path scripts, String python) {
        this.scripts = scripts.toAbsolutePath().normalize();
        this.python = python;
    }

    /** Dossier python-runner/ du dépôt (tests lancés depuis runner-service/ ou la racine), ou null. */
    static Path findScripts() {
        for (Path candidate : List.of(Path.of("..", "python-runner"), Path.of("python-runner"))) {
            if (Files.isRegularFile(candidate.resolve("validate.py")) && Files.isRegularFile(candidate.resolve("run.py"))) {
                return candidate;
            }
        }
        return null;
    }

    /** Interpréteur python3 >= 3.8 utilisable, ou null. */
    static String findPython() {
        try {
            Process p = new ProcessBuilder("python3", "-c", "import sys; print(sys.version_info >= (3, 8))")
                    .redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            return p.waitFor(20, TimeUnit.SECONDS) && "True".equals(out) ? "python3" : null;
        } catch (IOException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    /** Commande locale équivalente au conteneur décrit par ce corps de create. Pur (hors chemin des scripts). */
    @SuppressWarnings("unchecked")
    List<String> commandOf(Map<String, Object> body) {
        List<String> entrypoint = body.containsKey("Entrypoint") ? (List<String>) body.get("Entrypoint") : IMAGE_ENTRYPOINT;
        List<String> command = new ArrayList<>();
        for (int i = 0; i < entrypoint.size(); i++) {
            String part = entrypoint.get(i);
            if (i == 0 && part.equals("python3")) {
                command.add(python);
            } else if (part.startsWith(IMAGE_DIR)) {
                command.add(scripts.resolve(part.substring(IMAGE_DIR.length())).toString());
            } else {
                command.add(part);
            }
        }
        command.addAll((List<String>) body.get("Cmd"));
        return command;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void create(String name, Map<String, Object> body) {
        calls.add("create");
        try {
            Path workdir = Files.createTempDirectory("learnai-local-run-");
            containers.put(name, new Container(commandOf(body), (List<String>) body.get("Env"),
                    Boolean.TRUE.equals(body.get("OpenStdin")), workdir, new Process[1],
                    workdir.resolve(".stdout"), workdir.resolve(".stderr")));
        } catch (IOException e) {
            throw new DockerEngineException("create failed: " + e.getMessage());
        }
    }

    private Container require(String name) {
        Container c = containers.get(name);
        if (c == null) {
            throw new DockerEngineException("no such container " + name);
        }
        return c;
    }

    @Override
    public void start(String name) {
        calls.add("start");
        Container c = require(name);
        ProcessBuilder builder = new ProcessBuilder(c.command()).directory(c.workdir().toFile())
                .redirectOutput(c.stdout().toFile()).redirectError(c.stderr().toFile());
        builder.environment().clear();
        for (String entry : c.env()) {
            int eq = entry.indexOf('=');
            builder.environment().put(entry.substring(0, eq), entry.substring(eq + 1));
        }
        builder.environment().put("HOME", c.workdir().toString());
        if (!c.openStdin()) {
            builder.redirectInput(ProcessBuilder.Redirect.from(new java.io.File("/dev/null")));
        }
        try {
            c.process()[0] = builder.start();
        } catch (IOException e) {
            throw new DockerEngineException("start failed: " + e.getMessage());
        }
    }

    @Override
    public StdinStream attachStdin(String name) {
        calls.add("attach");
        Container c = require(name);
        return new StdinStream() {
            @Override
            public void send(byte[] data) {
                Process p = c.process()[0];
                if (p == null) {
                    throw new DockerEngineException("attach before start is buffered by Docker, not simulated");
                }
                try (var in = p.getOutputStream()) {
                    in.write(data);
                } catch (IOException e) {
                    // Programme déjà terminé : comme Docker, l'entrée est simplement perdue.
                }
            }

            @Override
            public void close() {
            }
        };
    }

    @Override
    public OptionalInt await(String name, Duration timeout) {
        calls.add("wait");
        Process p = require(name).process()[0];
        try {
            if (!p.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                return OptionalInt.empty();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return OptionalInt.empty();
        }
        return OptionalInt.of(p.exitValue());
    }

    @Override
    public DockerLogs.Captured logs(String name, int maxBytesPerStream) {
        calls.add("logs");
        Container c = require(name);
        byte[] out = read(c.stdout());
        byte[] err = read(c.stderr());
        return new DockerLogs.Captured(cut(out, maxBytesPerStream), cut(err, maxBytesPerStream),
                out.length > maxBytesPerStream, err.length > maxBytesPerStream);
    }

    private static byte[] read(Path file) {
        try (InputStream in = Files.newInputStream(file); ByteArrayOutputStream buf = new ByteArrayOutputStream()) {
            in.transferTo(buf);
            return buf.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String cut(byte[] bytes, int max) {
        return new String(bytes, 0, Math.min(bytes.length, max), StandardCharsets.UTF_8);
    }

    @Override
    public boolean remove(String name) {
        calls.add("delete");
        Container c = containers.remove(name);
        if (c == null) {
            return false;
        }
        Process p = c.process()[0];
        if (p != null) {
            p.descendants().forEach(ProcessHandle::destroyForcibly);
            p.destroyForcibly();
            try {
                p.waitFor(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        deleteTree(c.workdir());
        removed.add(name);
        return true;
    }

    private static void deleteTree(Path dir) {
        try (var paths = Files.walk(dir)) {
            paths.sorted(java.util.Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
        } catch (IOException e) {
            // dossier temporaire : sans conséquence
        }
    }

    /** Conteneurs encore présents (équivalent de « docker ps -a » filtré). */
    Set<String> containers() {
        return containers.keySet();
    }

    @Override
    public boolean available() {
        return true;
    }
}
