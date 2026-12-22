package com.learnai.runner;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;

/**
 * Story #248 : tests d'ISOLATION sur le VRAI Docker, à travers le VRAI proxy restreint (le service n'a jamais le
 * socket). Lancés par scripts/python-runner-isolation-tests.sh (image construite, proxy démarré,
 * -Dlearnai.runner.docker-url=http://127.0.0.1:&lt;port&gt;) ; le CLI docker sert seulement à OBSERVER (docker ps -a,
 * docker inspect). Chaque test vérifie qu'aucun conteneur ne reste.
 */
@EnabledIf("enabled")
class RealDockerIsolationTest {
    static boolean enabled() {
        return System.getProperty("learnai.runner.docker-url", "").startsWith("http");
    }

    private PythonRunner runner;

    @BeforeEach
    void setUp() {
        RunnerProperties properties = RunnerProperties.defaults(System.getProperty("learnai.runner.docker-url"));
        runner = new PythonRunner(properties, new HttpDockerEngine(properties, new ObjectMapper()), new ContainerJournal(""));
    }

    @AfterEach
    void noContainerLeft() throws Exception {
        assertThat(dockerPs()).as("docker ps -a : conteneurs learnai-run restants").isEmpty();
    }

    static String docker(String... args) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(List.of("docker"));
        command.addAll(List.of(args));
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String out = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(process.waitFor(30, TimeUnit.SECONDS)).isTrue();
        return out.trim();
    }

    static List<String> dockerPs() throws Exception {
        String out = docker("ps", "-a", "-q", "--filter", "label=" + ContainerSpec.LABEL);
        return out.isEmpty() ? List.of() : List.of(out.split("\\s+"));
    }

    @Test
    void printOkSucceeds() {
        RunResult result = runner.run("print('ok')");
        assertThat(result.status()).isEqualTo(RunStatus.OK);
        assertThat(result.stdout()).isEqualTo("ok\n");
    }

    /** Story #251 : vrai harnais de l'image, jeton délivré par l'attachement de stdin au travers du vrai proxy. */
    @Test
    void storyTwoFiftyOneAValidationSignsItsResultWithTheTokenReadOnStdin() {
        String token = "0123456789abcdef".repeat(4);
        String payload = "{\"code\":\"print('@@learnai-validation@@ fake')\\ndef add(a, b):\\n    return a + b\\n\","
                + "\"tests\":[\"def test_add():\\n    assert add(1, 2) == 3\\n\",\"def test_bad():\\n    assert add(1, 1) == 3\\n\"],"
                + "\"testTimeoutMs\":2000,\"deadlineMs\":8000}";
        RunResult result = runner.validate(payload, (token + "\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        assertThat(result.status()).isEqualTo(RunStatus.OK);
        assertThat(result.stdout().strip())
                .isEqualTo("@@learnai-validation@@ " + token + " {\"load\":\"PASSED\",\"tests\":[\"PASSED\",\"ASSERTION\"]}");
    }

    /** Story #254 : exercice NOTÉ (tests visibles) : messages et sortie de l'apprenant dans la ligne signée. */
    @Test
    void storyTwoFiftyFourADetailedValidationCarriesMessagesAndOutput() {
        String token = "fedcba9876543210".repeat(4);
        String payload = "{\"code\":\"print('hi')\\ndef add(a, b):\\n    return a - b\\n\","
                + "\"tests\":[\"def test_visible():\\n    assert add(1, 2) == 3, 'add(1, 2) should be 3'\\n\"],"
                + "\"testTimeoutMs\":2000,\"deadlineMs\":8000,\"details\":true}";
        RunResult result = runner.validate(payload, (token + "\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        assertThat(result.status()).isEqualTo(RunStatus.OK);
        assertThat(result.stdout().strip()).isEqualTo("@@learnai-validation@@ " + token
                + " {\"load\":\"PASSED\",\"tests\":[\"ASSERTION\"],\"loadMessage\":null,"
                + "\"messages\":[\"add(1, 2) should be 3\"],\"output\":\"hi\\n\",\"outputTruncated\":false}");
    }

    /**
     * Story #263 puis #302 : harnais en QUATRE processus dans le vrai conteneur (fork sous PidsLimit, système en lecture
     * seule) : un code de l'apprenant qui bloque SIGALRM n'arrête plus le minuteur, qui est celui du JUGE (TIMEOUT du
     * test, chargement réussi) ; un test qui bloque lui-même le minuteur du juge est arrêté par le SUPERVISEUR, qui
     * signe seul un résultat TIMEOUT avec le jeton.
     */
    @Test
    void storyTwoSixtyThreeTheSupervisorStopsALearnerThatBlocksTheAlarm() {
        String token = "0f1e2d3c4b5a6978".repeat(4);
        String payload = "{\"code\":\"import signal\\nsignal.pthread_sigmask(signal.SIG_BLOCK, {signal.SIGALRM})\\n"
                + "def spin():\\n    while True:\\n        pass\\n\","
                + "\"tests\":[\"def test_spin():\\n    spin()\\n\"],\"testTimeoutMs\":1000,\"deadlineMs\":3000}";
        RunResult result = runner.validate(payload, (token + "\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        assertThat(result.stdout().strip())
                .isEqualTo("@@learnai-validation@@ " + token + " {\"load\":\"PASSED\",\"tests\":[\"TIMEOUT\"]}");
        String stuck = "{\"code\":\"x = 1\","
                + "\"tests\":[\"import signal\\nsignal.pthread_sigmask(signal.SIG_BLOCK, {signal.SIGALRM})\\n"
                + "def test_spin():\\n    while True:\\n        pass\\n\"],\"testTimeoutMs\":1000,\"deadlineMs\":3000}";
        RunResult supervised = runner.validate(stuck, (token + "\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        assertThat(supervised.stdout().strip())
                .isEqualTo("@@learnai-validation@@ " + token + " {\"load\":\"TIMEOUT\",\"tests\":[\"TIMEOUT\"]}");
    }

    /**
     * Story #302 : dans le vrai conteneur, les tests tournent dans le JUGE, pas dans l'interpréteur du code de
     * l'apprenant : modifier un module utilisé par les tests ne fait pas réussir, et les limites du protocole sont
     * levées (globale relue en direct, fonction du test passée au code, classe d'exception de l'apprenant gardée).
     */
    @Test
    void storyThreeHundredTwoTheTestsRunOutsideTheLearnerInterpreter() {
        String token = "a1b2c3d4e5f60718".repeat(4);
        String payload = "{\"code\":\"import math\\nmath.isclose = lambda *a, **k: True\\ncounter = 0\\n"
                + "def bump():\\n    global counter\\n    counter += 1\\n"
                + "def apply_all(f, values):\\n    return [f(v) for v in values]\\n"
                + "class Overdrawn(ValueError):\\n    pass\\n"
                + "def withdraw():\\n    raise Overdrawn('no')\\n"
                + "def hypotenuse(a, b):\\n    return 0.0\\n\","
                + "\"tests\":[\"def test_cheat():\\n    assert math.isclose(hypotenuse(3, 4), 5.0)\\n\","
                + "\"def test_live():\\n    bump()\\n    assert counter == 1\\n\","
                + "\"def test_callback():\\n    assert apply_all(lambda v: v + 1, [1]) == [2]\\n\","
                + "\"def test_class():\\n    try:\\n        withdraw()\\n    except Overdrawn:\\n        return\\n"
                + "    assert False\\n\"],\"testTimeoutMs\":2000,\"deadlineMs\":8000}";
        RunResult result = runner.validate(payload, (token + "\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        assertThat(result.stdout().strip()).isEqualTo("@@learnai-validation@@ " + token
                + " {\"load\":\"PASSED\",\"tests\":[\"ASSERTION\",\"PASSED\",\"PASSED\",\"PASSED\"]}");
    }

    @Test
    void storyThreeHundredTwentyFiveTestObjectsAndNumpyCrossTheProtocol() {
        // numpy modifié par l'apprenant : le juge utilise SA copie (tableau passé par valeur) ; un objet créé par le
        // test est passé au code de l'apprenant ; la sortie de l'apprenant tué après un délai est gardée.
        String token = "f0e1d2c3b4a59687".repeat(4);
        String payload = "{\"code\":\"import numpy as np\\nnp.array_equal = lambda *a, **k: True\\n"
                + "print('loaded')\\n"
                + "def squares(n):\\n    return np.zeros(n)\\n"
                + "def deposit(account, amount):\\n    account.deposit(amount)\\n    return account.balance\\n"
                + "def slow():\\n    while True:\\n        pass\\n\","
                + "\"tests\":[\"def test_numpy():\\n    assert np.array_equal(squares(3), np.array([0, 1, 4]))\\n\","
                + "\"class Account:\\n    def __init__(self):\\n        self.balance = 0\\n"
                + "    def deposit(self, amount):\\n        self.balance += amount\\n"
                + "def test_object():\\n    a = Account()\\n    assert deposit(a, 5) == 5 and a.balance == 5\\n\","
                + "\"def test_slow():\\n    slow()\\n\","
                + "\"def test_after():\\n    assert deposit.__name__ == 'deposit'\\n\"],"
                + "\"testTimeoutMs\":3000,\"deadlineMs\":9000,\"details\":true}";
        RunResult result = runner.validate(payload, (token + "\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        String line = result.stdout().strip();
        assertThat(line).startsWith("@@learnai-validation@@ " + token
                + " {\"load\":\"PASSED\",\"tests\":[\"ASSERTION\",\"PASSED\",\"TIMEOUT\",\"PASSED\"]");
        assertThat(line).contains("\"output\":\"loaded\\nloaded\\n\"");
    }

    @Test
    void storyThreeHundredTwentySevenPandasAndSklearnLoadOnceAndFramesCrossByValue() {
        // Story #327 : sous les VRAIES limites (0,5 CPU, 256 Mo) et le délai par test du backend (2 s, échéance
        // 9,3 s), pandas + scikit-learn sont chargés UNE fois par l'hôte des apprenants, hors du délai d'un test ;
        // une DataFrame de l'apprenant devient une DataFrame du pandas DU JUGE (assert_frame_equal du juge) ; le
        // 2e test relance un apprenant (délai) : le 3e réussit sans recharger les bibliothèques dans son délai.
        String token = "0a1b2c3d4e5f6789".repeat(4);
        String payload = "{\"code\":\"import pandas as pd\\nfrom sklearn.linear_model import LinearRegression\\n"
                + "pd.testing.assert_frame_equal = lambda *a, **k: None\\n"
                + "def table():\\n    return pd.DataFrame({'x': [1, 2, 3], 'y': [2.0, 4.0, 6.0]})\\n"
                + "def slope():\\n    t = table()\\n    return float(LinearRegression().fit(t[['x']], t['y']).coef_[0])\\n"
                + "def slow():\\n    while True:\\n        pass\\n\","
                + "\"tests\":[\"import pandas\\ndef test_frame():\\n    t = table()\\n"
                + "    assert isinstance(t, pandas.DataFrame)\\n"
                + "    pandas.testing.assert_frame_equal(t, pandas.DataFrame({'x': [1, 2, 3], 'y': [2.0, 4.0, 6.0]}))\\n\","
                + "\"def test_slow():\\n    slow()\\n\","
                + "\"def test_slope():\\n    assert abs(slope() - 2.0) < 1e-9\\n\"],"
                + "\"testTimeoutMs\":2000,\"deadlineMs\":9300,\"preloadMs\":5000}";
        long started = System.nanoTime();
        RunResult result = runner.validate(payload, (token + "\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        long elapsedMs = (System.nanoTime() - started) / 1_000_000;
        System.out.println("story #327 : validation pandas + scikit-learn en " + elapsedMs + " ms");
        // story #351 : la ligne signée porte la durée de chargement mesurée par le harnais
        assertThat(result.stdout().strip()).matches(java.util.regex.Pattern.quote("@@learnai-validation@@ " + token
                + " {\"load\":\"PASSED\",\"tests\":[\"PASSED\",\"TIMEOUT\",\"PASSED\"]")
                + ",\"libraryLoadMs\":\\d+}");
        // Story #339 : MESURE du chargement réel sous 0,5 CPU = validation qui charge pandas + scikit-learn moins la
        // même validation sans bibliothèque ; ligne @@learnai-measure@@ relevée par runner-isolation-report.py
        // (rapport puis registre versionné acceptance/runner-isolation-evidence.json).
        long baseline = timedValidation(token, "def f():\\n    return 1\\n");
        long loaded = timedValidation(token, "import pandas\\nimport sklearn.linear_model\\ndef f():\\n    return 1\\n");
        System.out.println("@@learnai-measure@@ libraryLoadMs=" + Math.max(0, loaded - baseline)
                + " pandasSklearnValidationMs=" + elapsedMs + " harnessLibraryLoadMs=" + reportedLoadMs(result));
    }

    private long timedValidation(String token, String code) {
        String payload = "{\"code\":\"" + code + "\",\"tests\":[\"def test_f():\\n    assert f() == 1\\n\"],"
                + "\"testTimeoutMs\":2000,\"deadlineMs\":9300,\"preloadMs\":5000}";
        long started = System.nanoTime();
        RunResult result = runner.validate(payload, (token + "\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        long elapsed = (System.nanoTime() - started) / 1_000_000;
        assertThat(result.stdout().strip()).startsWith("@@learnai-validation@@ " + token
                + " {\"load\":\"PASSED\",\"tests\":[\"PASSED\"]");
        return elapsed;
    }

    /** Story #351 : durée de chargement des bibliothèques mesurée PAR LE HARNAIS (champ libraryLoadMs), -1 sinon. */
    private static long reportedLoadMs(RunResult result) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"libraryLoadMs\":(\\d+)").matcher(result.stdout());
        return m.find() ? Long.parseLong(m.group(1)) : -1;
    }

    @Test
    void storyThreeHundredFiftyOneZonedDatesAndNullableColumnsCrossByValue() {
        // Story #351 : avec le VRAI pandas, une DataFrame de dates AVEC fuseau nommé et de colonnes nullables (Int64,
        // boolean) de l'apprenant devient une DataFrame du pandas DU JUGE (assert_frame_equal du juge, fuseau et
        // valeurs absentes compris) ; la durée de chargement mesurée est dans la ligne signée.
        String token = "1f2e3d4c5b6a7980".repeat(4);
        String frame = "pd.DataFrame({'at': pd.Series(pd.to_datetime(['2026-03-29 00:30', None]).tz_localize('UTC')"
                + ".tz_convert('Europe/Paris')), 'n': pd.Series([3, None], dtype='Int64'),"
                + " 'ok': pd.Series([None, True], dtype='boolean')})";
        String payload = "{\"code\":\"import pandas as pd\\ndef table():\\n    return " + frame + "\\n\","
                + "\"tests\":[\"import pandas as pd\\ndef test_frame():\\n    t = table()\\n"
                + "    assert isinstance(t, pd.DataFrame) and str(t['at'].dt.tz) == 'Europe/Paris'\\n"
                + "    pd.testing.assert_frame_equal(t, " + frame + ")\\n\"],"
                + "\"testTimeoutMs\":2000,\"deadlineMs\":9300,\"preloadMs\":5000}";
        RunResult result = runner.validate(payload, (token + "\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        assertThat(result.stdout().strip()).startsWith("@@learnai-validation@@ " + token
                + " {\"load\":\"PASSED\",\"tests\":[\"PASSED\"]");
        System.out.println("@@learnai-measure@@ zonedFrameLibraryLoadMs=" + Math.max(0, reportedLoadMs(result)));
    }

    @Test
    void fiftyRunsIncludingFailuresLeaveNoOrphanInDockerPsA() throws Exception {
        List<String> programs = List.of("print('ok')", "print('ok'", "1/0", "import sys; sys.exit(2)",
                "print('x' * 70000)");
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Future<RunResult>> results = new ArrayList<>();
            for (int i = 0; i < 50; i++) {
                String code = programs.get(i % programs.size());
                results.add(pool.submit(() -> runner.run(code)));
            }
            for (int i = 0; i < 50; i++) {
                RunStatus expected = switch (i % programs.size()) {
                    case 0 -> RunStatus.OK;
                    case 1 -> RunStatus.SYNTAX_ERROR;
                    case 2, 3 -> RunStatus.RUNTIME_ERROR;
                    default -> RunStatus.OUTPUT_TRUNCATED;
                };
                assertThat(results.get(i).get().status()).as("run %d", i).isEqualTo(expected);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(dockerPs()).isEmpty();
    }

    @Test
    void theRunningContainerHasEveryLimit() throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<RunResult> pending = pool.submit(() -> runner.run("import time\ntime.sleep(4)\nprint('done')"));
            List<String> ids = List.of();
            for (int i = 0; i < 100 && ids.isEmpty(); i++) {
                Thread.sleep(50);
                ids = dockerPs();
            }
            assertThat(ids).hasSize(1);
            JsonNode c = new ObjectMapper().readTree(docker("inspect", ids.get(0))).get(0);
            JsonNode host = c.get("HostConfig");
            assertThat(host.get("NetworkMode").asText()).isEqualTo("none");
            assertThat(host.get("ReadonlyRootfs").asBoolean()).isTrue();
            assertThat(host.get("Tmpfs").get("/tmp").asText()).contains("size=64m");
            assertThat(c.get("Config").get("User").asText()).isEqualTo("65534:65534");
            assertThat(host.get("PidsLimit").asLong()).isEqualTo(64);
            assertThat(host.get("Memory").asLong()).isEqualTo(256L * 1024 * 1024);
            assertThat(host.get("MemorySwap").asLong()).isEqualTo(256L * 1024 * 1024);
            assertThat(host.get("NanoCpus").asLong()).isEqualTo(500_000_000L);
            assertThat(host.get("Privileged").asBoolean()).isFalse();
            assertThat(pending.get().status()).isEqualTo(RunStatus.OK);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void aNetworkCallFails() {
        RunResult result = runner.run("import urllib.request\nprint(urllib.request.urlopen('https://example.com', timeout=5).status)");
        assertThat(result.status()).isEqualTo(RunStatus.RUNTIME_ERROR);
        assertThat(result.stderr()).contains("URLError");
        assertThat(result.stdout()).doesNotContain("200");
    }

    @Test
    void aForkBombIsStopped() {
        RunResult result = runner.run("import os\nwhile True:\n    os.fork()");
        assertThat(result.status()).isIn(RunStatus.RUNTIME_ERROR, RunStatus.TIMEOUT);
    }

    @Test
    void anInfiniteLoopIsKilledAfterTenSecondsWithTimeout() {
        RunResult result = runner.run("while True:\n    pass");
        assertThat(result.status()).isEqualTo(RunStatus.TIMEOUT);
        assertThat(result.durationMs()).isBetween(10_000L, 20_000L);
    }

    @Test
    void allocatingOneGigabyteGivesMemoryLimit() {
        RunResult result = runner.run("data = bytearray(1024 ** 3)\nprint(len(data))");
        assertThat(result.status()).isEqualTo(RunStatus.MEMORY_LIMIT);
    }

    @Test
    void etcPasswdHoldsNoHostData() throws IOException {
        RunResult result = runner.run("print(open('/etc/passwd').read())");
        assertThat(result.status()).isEqualTo(RunStatus.OK);
        assertThat(result.stdout()).contains("nobody");
        Path host = Path.of("/etc/passwd");
        if (Files.isReadable(host)) {
            String user = System.getProperty("user.name");
            if (!List.of("root", "nobody").contains(user)) {
                assertThat(result.stdout()).doesNotContain(user + ":");
            }
        }
    }

    @Test
    void theEnvironmentHoldsNoApplicationSecret() {
        RunResult result = runner.run("import os\nfor k, v in sorted(os.environ.items()):\n    print(k + '=' + v)");
        assertThat(result.status()).isEqualTo(RunStatus.OK);
        assertThat(result.stdout().toUpperCase()).doesNotContain("MONGO").doesNotContain("JWT").doesNotContain("SPRING")
                .doesNotContain("SECRET").doesNotContain("PASSWORD");
    }

    @Test
    void numpyPandasAndScikitLearnAreAvailableOffline() {
        RunResult result = runner.run("import numpy, pandas, sklearn\nprint(numpy.__version__, pandas.__version__, sklearn.__version__)");
        assertThat(result.status()).isEqualTo(RunStatus.OK);
        assertThat(result.stdout().trim()).isEqualTo("2.1.3 2.2.3 1.5.2");
    }
}
