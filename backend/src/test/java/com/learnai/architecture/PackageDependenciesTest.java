package com.learnai.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Dépendances entre packages de domaine, lues dans les sources ({@code import} et noms qualifiés) : la roadmap
 * ne connaît ni le positionnement ({@code roadmap.LearnerPlacements}) ni la progression
 * ({@code roadmap.LearnerProgress}) ; le cours ne connaît pas la progression ; aucun cycle entre packages.
 */
class PackageDependenciesTest {

    private static final Path SOURCES = Path.of("src/main/java/com/learnai");
    private static final Pattern REFERENCE = Pattern.compile("com\\.learnai\\.([a-z]+)\\.");

    private static Map<String, Set<String>> dependencies;

    @BeforeAll
    static void readSources() throws IOException {
        dependencies = new TreeMap<>();
        try (Stream<Path> files = Files.walk(SOURCES)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                Path relative = SOURCES.relativize(file);
                if (relative.getNameCount() < 2) {
                    continue; // classes du package racine (application)
                }
                String pkg = relative.getName(0).toString();
                Set<String> deps = dependencies.computeIfAbsent(pkg, k -> new TreeSet<>());
                Matcher m = REFERENCE.matcher(Files.readString(file));
                while (m.find()) {
                    if (!m.group(1).equals(pkg)) {
                        deps.add(m.group(1));
                    }
                }
            }
        }
    }

    private static Set<String> reachableFrom(String pkg) {
        Set<String> seen = new HashSet<>();
        Deque<String> todo = new ArrayDeque<>(dependencies.getOrDefault(pkg, Set.of()));
        while (!todo.isEmpty()) {
            String next = todo.pop();
            if (seen.add(next)) {
                todo.addAll(dependencies.getOrDefault(next, Set.of()));
            }
        }
        return seen;
    }

    @Test
    void sourcesAreFound() {
        assertThat(dependencies).containsKeys("roadmap", "placement", "progress", "course");
    }

    @Test
    void roadmapDoesNotDependOnPlacement() {
        assertThat(dependencies.get("roadmap")).doesNotContain("placement");
        assertThat(reachableFrom("roadmap")).doesNotContain("placement");
    }

    @Test
    void placementDependsOnRoadmapWithoutCycle() {
        assertThat(dependencies.get("placement")).contains("roadmap");
        assertThat(reachableFrom("placement")).doesNotContain("placement");
    }

    @Test
    void onlyTheWebLayerReferencesPlacementFromOutside() {
        dependencies.forEach((pkg, deps) -> {
            if (!pkg.equals("placement") && !pkg.equals("web")) {
                assertThat(deps).as(pkg).doesNotContain("placement");
            }
        });
    }

    @Test
    void roadmapDoesNotDependOnProgress() {
        assertThat(dependencies.get("roadmap")).doesNotContain("progress");
        assertThat(dependencies.get("progress")).contains("roadmap");
    }

    @Test
    void courseDoesNotDependOnProgress() {
        assertThat(dependencies.get("course")).doesNotContain("progress");
        assertThat(reachableFrom("course")).doesNotContain("progress");
    }

    @Test
    void noPackageDependsOnItselfThroughOthers() {
        assertThat(dependencies.keySet()).allSatisfy(pkg ->
                assertThat(reachableFrom(pkg)).as("cycle through " + pkg + " " + dependencies).doesNotContain(pkg));
    }
}
