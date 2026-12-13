package com.learnai.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Story #157 : garde du partage des contextes Spring. Une classe de test dont la seule configuration est la base
 * MongoDB en mémoire doit hériter de {@link SharedContextIntegrationTest} au lieu de déclarer sa propre méthode
 * {@code @DynamicPropertySource} (qui lui donnerait un contexte, donc un démarrage, à elle seule).
 */
class SharedContextGuardTest {

    private static final Pattern OWN_MONGO_ONLY = Pattern.compile(
            "@DynamicPropertySource\\s+static void \\w+\\(DynamicPropertyRegistry registry\\)\\s*\\{\\s*"
                    + "InMemoryMongo\\.register\\(registry\\);\\s*}");

    /** Ce qui justifie un contexte propre (configuration différente du contexte partagé). */
    private static final List<String> OWN_CONFIGURATION = List.of("@SpringBootTest(", "@MockitoSpyBean",
            "@MockitoBean", "@TestPropertySource", "@Import", "@DirtiesContext", "@ActiveProfiles",
            "@TestConfiguration", "@Configuration", "@Bean", "@ContextConfiguration", "@AutoConfigureMockMvc(");

    static List<String> classesThatShouldShareTheContext(Path root) throws IOException {
        List<String> found = new ArrayList<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                String source = Files.readString(file);
                if (file.getFileName().toString().equals("SharedContextIntegrationTest.java")
                        || file.getFileName().toString().equals("AdminContextIntegrationTest.java")) {
                    continue;
                }
                if (OWN_MONGO_ONLY.matcher(source).find()
                        && OWN_CONFIGURATION.stream().noneMatch(source::contains)) {
                    found.add(root.relativize(file).toString());
                }
            }
        }
        return found;
    }

    @Test
    void integrationTestsWithoutOwnConfigurationShareOneContext() throws IOException {
        assertThat(classesThatShouldShareTheContext(Path.of("src/test/java"))).isEmpty();
    }

    @Test
    void theGuardRecognisesAClassThatStartsItsOwnContextForNothing(@org.junit.jupiter.api.io.TempDir Path dir)
            throws IOException {
        Files.writeString(dir.resolve("LonelyIntegrationTest.java"), """
                @SpringBootTest
                class LonelyIntegrationTest {
                    @DynamicPropertySource
                    static void mongo(DynamicPropertyRegistry registry) {
                        InMemoryMongo.register(registry);
                    }
                }
                """);
        Files.writeString(dir.resolve("SpyIntegrationTest.java"), """
                @SpringBootTest
                class SpyIntegrationTest {
                    @DynamicPropertySource
                    static void mongo(DynamicPropertyRegistry registry) {
                        InMemoryMongo.register(registry);
                    }
                    @MockitoSpyBean
                    Object spy;
                }
                """);
        assertThat(classesThatShouldShareTheContext(dir)).containsExactly("LonelyIntegrationTest.java");
    }
}
