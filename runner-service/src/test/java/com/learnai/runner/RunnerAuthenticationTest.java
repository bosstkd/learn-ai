package com.learnai.runner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Story #254 : jeton partagé backend <-> service d'exécution. */
class RunnerAuthenticationTest {
    private static final String TOKEN = "f".repeat(48);

    @Test
    void aConfiguredTokenIsComparedExactly() {
        RunnerAuthentication auth = new RunnerAuthentication(TOKEN, null, true);
        assertThat(auth.state()).isEqualTo(RunnerAuthentication.State.REQUIRED);
        assertThat(auth.accepts(TOKEN)).isTrue();
        assertThat(auth.accepts(TOKEN + "0")).isFalse();
        assertThat(auth.accepts(null)).isFalse();
        assertThat(auth.accepts("")).isFalse();
    }

    @Test
    void aShortTokenIsRefusedAtStartup() {
        assertThatThrownBy(() -> new RunnerAuthentication("short", null, true))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void withoutTokenEveryRunIsRefusedUnlessExplicitlyOpen() {
        RunnerAuthentication closed = new RunnerAuthentication("", null, true);
        assertThat(closed.state()).isEqualTo(RunnerAuthentication.State.MISSING_TOKEN);
        assertThat(closed.accepts("anything")).isFalse();
        assertThat(closed.accepts(null)).isFalse();
        RunnerAuthentication open = new RunnerAuthentication(null, null, false);
        assertThat(open.state()).isEqualTo(RunnerAuthentication.State.DISABLED);
        assertThat(open.accepts(null)).isTrue();
    }

    @Test
    void theTokenFileWrittenLaterByTheBackendIsPickedUpAndFollowed(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("token");
        RunnerAuthentication auth = new RunnerAuthentication(null, file.toString(), true);
        assertThat(auth.accepts(TOKEN)).isFalse();
        assertThat(auth.state()).isEqualTo(RunnerAuthentication.State.MISSING_TOKEN);
        Files.writeString(file, TOKEN + "\n");
        assertThat(auth.accepts(TOKEN)).isTrue();
        String other = "a".repeat(40);
        Files.writeString(file, other);
        Files.setLastModifiedTime(file, FileTime.fromMillis(Files.getLastModifiedTime(file).toMillis() + 5000));
        assertThat(auth.accepts(TOKEN)).isFalse();
        assertThat(auth.accepts(other)).isTrue();
    }

    @Test
    void aTooShortTokenFileIsIgnored(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("token");
        Files.writeString(file, "abc");
        RunnerAuthentication auth = new RunnerAuthentication(null, file.toString(), true);
        assertThat(auth.accepts("abc")).isFalse();
    }
}
