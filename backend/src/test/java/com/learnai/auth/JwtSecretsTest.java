package com.learnai.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Dette « secret JWT facultatif » : obligatoire en production, persistant via un fichier. */
class JwtSecretsTest {

    @TempDir
    Path dir;

    @Test
    void explicitSecretWinsAndMustBeLongEnough() {
        assertThat(JwtSecrets.resolve("s".repeat(32), dir.resolve("f").toString(), true))
                .isEqualTo("s".repeat(32).getBytes(StandardCharsets.UTF_8));
        assertThat(Files.exists(dir.resolve("f"))).isFalse();
        assertThatThrownBy(() -> JwtSecrets.resolve("short", null, false))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("JWT_SECRET");
    }

    @Test
    void requiredSecretRefusesToStartWithoutSecretOrFile() {
        assertThatThrownBy(() -> JwtSecrets.resolve("", "", true))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("JWT_SECRET");
        assertThatThrownBy(() -> new JwtService(" ", null, true, Duration.ofDays(7), Duration.ofHours(1),
                Clock.systemUTC())).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void withoutRequirementABlankSecretFallsBackToARandomKey() {
        byte[] first = JwtSecrets.resolve(null, null, false);
        assertThat(first).hasSize(32).isNotEqualTo(JwtSecrets.resolve(null, null, false));
    }

    @Test
    void secretFileIsGeneratedOnceThenReusedSoSessionsSurviveARestart() throws Exception {
        Path file = dir.resolve("secrets/jwt-secret");
        byte[] generated = JwtSecrets.resolve("", file.toString(), true);
        assertThat(generated.length).isGreaterThanOrEqualTo(32);
        assertThat(Files.readString(file).trim().getBytes(StandardCharsets.UTF_8)).isEqualTo(generated);
        if (Files.getFileStore(file).supportsFileAttributeView("posix")) {
            assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file))).isEqualTo("rw-------");
        }

        // « Redémarrage » : même clé => un jeton émis avant reste valide.
        Duration ttl = Duration.ofDays(7);
        JwtService before = new JwtService("", file.toString(), true, ttl, Duration.ofHours(1), Clock.systemUTC());
        JwtService after = new JwtService("", file.toString(), true, ttl, Duration.ofHours(1), Clock.systemUTC());
        assertThat(after.verify(before.generate("u1", "a@b.co"))).contains("u1");
    }

    @Test
    void tooShortSecretFileIsRefused() throws Exception {
        Path file = dir.resolve("jwt-secret");
        Files.writeString(file, "short\n");
        assertThatThrownBy(() -> JwtSecrets.resolve(null, file.toString(), true))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("JWT_SECRET_FILE");
    }
}
