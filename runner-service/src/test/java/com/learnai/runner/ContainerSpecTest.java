package com.learnai.runner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Story #248 : chaque conteneur est créé avec TOUTES les limites (et le proxy les exige aussi). */
class ContainerSpecTest {
    @Test
    @SuppressWarnings("unchecked")
    void theContainerHasNoNetworkAReadOnlyRootATmpfsOf64MbANonRootUserAndBoundedResources() {
        Map<String, Object> body = ContainerSpec.body(RunnerProperties.defaults("http://p:2375"), "print('ok')");
        Map<String, Object> host = (Map<String, Object>) body.get("HostConfig");
        assertThat(body.get("Image")).isEqualTo("learnai-python-runner:1.8.0");
        assertThat(body.get("Cmd")).isEqualTo(List.of("print('ok')"));
        assertThat(body.get("NetworkDisabled")).isEqualTo(true);
        assertThat(host.get("NetworkMode")).isEqualTo("none");
        assertThat(host.get("ReadonlyRootfs")).isEqualTo(true);
        assertThat((Map<String, String>) host.get("Tmpfs")).containsOnlyKeys("/tmp");
        assertThat(((Map<String, String>) host.get("Tmpfs")).get("/tmp")).contains("size=64m").contains("noexec");
        assertThat(body.get("User")).isEqualTo("65534:65534");
        assertThat(host.get("PidsLimit")).isEqualTo(64L);
        assertThat(host.get("Memory")).isEqualTo(256L * 1024 * 1024);
        assertThat(host.get("MemorySwap")).as("pas de swap : mémoire + swap = mémoire").isEqualTo(host.get("Memory"));
        assertThat(host.get("NanoCpus")).isEqualTo(500_000_000L);
        assertThat(host.get("Privileged")).isEqualTo(false);
        assertThat(host.get("CapDrop")).isEqualTo(List.of("ALL"));
        assertThat((List<String>) host.get("SecurityOpt")).contains("no-new-privileges");
        assertThat(host.get("AutoRemove")).isEqualTo(false);
        assertThat(host).doesNotContainKeys("Binds", "Mounts", "VolumesFrom", "Devices", "CapAdd", "PortBindings");
        assertThat(body).doesNotContainKeys("Volumes", "ExposedPorts");
        assertThat(((Map<String, String>) body.get("Labels"))).containsEntry(ContainerSpec.LABEL, "1");
    }

    @Test
    @SuppressWarnings("unchecked")
    void storyTwoFiftyOneAValidationRunsTheHarnessWithTheSameLimitsAndAOneShotStdin() {
        RunnerProperties p = RunnerProperties.defaults("http://p:2375");
        Map<String, Object> body = ContainerSpec.validationBody(p, "{\"code\":\"x\"}");
        Map<String, Object> plain = ContainerSpec.body(p, "{\"code\":\"x\"}");
        assertThat(body.get("Entrypoint")).isEqualTo(List.of("python3", "-I", "-B", "/opt/learnai/validate.py"));
        assertThat(body.get("Cmd")).isEqualTo(List.of("{\"code\":\"x\"}"));
        assertThat(body.get("OpenStdin")).isEqualTo(true);
        assertThat(body.get("StdinOnce")).isEqualTo(true);
        assertThat(body.get("Tty")).isEqualTo(false);
        assertThat(body.get("HostConfig")).isEqualTo(plain.get("HostConfig"));
        assertThat(body.get("Env")).isEqualTo(plain.get("Env"));
        assertThat(plain).doesNotContainKey("Entrypoint");
    }

    @Test
    void theEnvironmentIsFixedAndHoldsNoApplicationSecret() {
        @SuppressWarnings("unchecked")
        List<String> env = (List<String>) ContainerSpec.body(RunnerProperties.defaults("http://p:2375"), "").get("Env");
        assertThat(env).isEqualTo(ContainerSpec.ENVIRONMENT);
        assertThat(env).noneMatch(v -> v.toUpperCase().matches(".*(MONGO|JWT|SPRING|SECRET|PASSWORD|TOKEN|MAIL).*"));
    }

    @Test
    void containerNamesAreUniqueAndMatchTheProxyPattern() {
        String a = ContainerSpec.newName();
        assertThat(a).matches("learnai-run-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
        assertThat(ContainerSpec.newName()).isNotEqualTo(a);
    }

    @Test
    void theLimitsCanBeLoweredButNeverRaised() {
        RunnerProperties d = RunnerProperties.defaults("http://p:2375");
        assertThat(d.timeout()).isEqualTo(Duration.ofSeconds(10));
        assertThat(d.maxOutputBytes()).isEqualTo(64 * 1024);
        assertThat(d.maxConcurrent()).isEqualTo(4);
        assertThat(d.queueWait()).isEqualTo(Duration.ofSeconds(5));
        assertThat(RunnerProperties.tmpfsBytes("64m")).isEqualTo(64L * 1024 * 1024);
        assertThat(RunnerProperties.tmpfsBytes("1024k")).isEqualTo(1024L * 1024);
        assertThatThrownBy(() -> new RunnerProperties("http://p", null, null, Duration.ofSeconds(11), 0, 0, 0, null,
                null, 0, 0, null, 0, null, null, null)).hasMessageContaining("10 s");
        assertThatThrownBy(() -> new RunnerProperties("http://p", null, null, null, 512L * 1024 * 1024, 0, 0, null,
                null, 0, 0, null, 0, null, null, null)).hasMessageContaining("256");
        assertThatThrownBy(() -> new RunnerProperties("http://p", null, null, null, 0, 1_000_000_000L, 0, null,
                null, 0, 0, null, 0, null, null, null)).hasMessageContaining("CPU");
        assertThatThrownBy(() -> new RunnerProperties("http://p", null, null, null, 0, 0, 128, null,
                null, 0, 0, null, 0, null, null, null)).hasMessageContaining("64");
        assertThatThrownBy(() -> new RunnerProperties("http://p", null, null, null, 0, 0, 0, "128m",
                null, 0, 0, null, 0, null, null, null)).hasMessageContaining("tmpfs");
        assertThatThrownBy(() -> new RunnerProperties("http://p", null, null, null, 0, 0, 0, null,
                "0:0", 0, 0, null, 0, null, null, null)).hasMessageContaining("non root");
        assertThatThrownBy(() -> new RunnerProperties("http://p", null, null, null, 0, 0, 0, null,
                null, 100_000, 0, null, 0, null, null, null)).hasMessageContaining("64 KiB");
        assertThatThrownBy(() -> new RunnerProperties("http://p", null, null, null, 0, 0, 0, null,
                null, 0, 8, null, 0, null, null, null)).hasMessageContaining("max-concurrent");
        assertThatThrownBy(() -> new RunnerProperties("http://p", null, null, null, 0, 0, 0, null,
                null, 0, 0, Duration.ofSeconds(6), 0, null, null, null)).hasMessageContaining("5 s");
    }

    @Test
    void storyThreeThirtyNineTheLoadingOfLibrariesHasItsOwnCappedBudget() {
        RunnerProperties d = RunnerProperties.defaults("http://p");
        assertThat(d.preloadAllowance()).isEqualTo(Duration.ofSeconds(5));
        assertThat(d.validationTimeout()).isEqualTo(Duration.ofSeconds(15));
        assertThat(new RunnerProperties("http://p", null, null, Duration.ofSeconds(4), 0, 0, 0, null, null, 0, 0,
                null, 0, null, null, Duration.ZERO).validationTimeout()).isEqualTo(Duration.ofSeconds(4));
        assertThatThrownBy(() -> new RunnerProperties("http://p", null, null, null, 0, 0, 0, null, null, 0, 0,
                null, 0, null, null, Duration.ofSeconds(6))).hasMessageContaining("preload-allowance");
        assertThatThrownBy(() -> new RunnerProperties("http://p", null, null, null, 0, 0, 0, null, null, 0, 0,
                null, 0, null, null, Duration.ofSeconds(-1))).hasMessageContaining("preload-allowance");
    }
}
