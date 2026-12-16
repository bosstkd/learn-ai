package com.learnai.exercise;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.i18n.LocalizedText;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

/**
 * Exercices de code livrés (story #61), lus et VALIDÉS au démarrage (fichier invalide => démarrage refusé), motif
 * {@code app.exercises.pattern} (env {@code CODE_EXERCISE_PATTERN}, défaut {@code classpath*:exercises/*.json}) ;
 * nom du fichier = identifiant du cours ; au plus un exercice par cours.
 */
@Component
public class CodeExerciseCatalog {

    private final Map<String, CodeExercise> byCourse;

    @Autowired
    public CodeExerciseCatalog(@Value("${app.exercises.pattern:classpath*:exercises/*.json}") String pattern,
                               ObjectMapper mapper) {
        this(read(pattern, mapper));
    }

    /** Catalogue en mémoire (tests). */
    public CodeExerciseCatalog(Collection<CodeExercise> exercises) {
        Map<String, CodeExercise> map = new TreeMap<>();
        for (CodeExercise exercise : exercises) {
            List<String> problems = exercise.problems();
            if (!problems.isEmpty()) {
                throw new IllegalStateException("Invalid code exercise " + exercise.courseId() + ": " + problems);
            }
            if (map.put(exercise.courseId(), exercise) != null) {
                throw new IllegalStateException("Two code exercises for course " + exercise.courseId());
            }
        }
        // Story #250 : l'identifiant d'exercice sert aussi d'adresse (POST /api/exercises/{id}/run) : unique.
        long distinctIds = map.values().stream().map(CodeExercise::id).distinct().count();
        if (distinctIds != map.size()) {
            throw new IllegalStateException("Two code exercises share the same id");
        }
        this.byCourse = Map.copyOf(map);
    }

    public Optional<CodeExercise> find(String courseId) {
        return Optional.ofNullable(courseId == null ? null : byCourse.get(courseId));
    }

    /** Story #250 : exercice d'après son identifiant (unique sur le catalogue). */
    public Optional<CodeExercise> findById(String exerciseId) {
        if (exerciseId == null) {
            return Optional.empty();
        }
        return byCourse.values().stream().filter(e -> exerciseId.equals(e.id())).findFirst();
    }

    public Collection<CodeExercise> all() {
        return new TreeMap<>(byCourse).values();
    }

    private static List<CodeExercise> read(String pattern, ObjectMapper mapper) {
        List<CodeExercise> exercises = new ArrayList<>();
        try {
            for (Resource resource : new PathMatchingResourcePatternResolver().getResources(pattern)) {
                String file = resource.getFilename();
                if (file == null || !file.endsWith(".json")) {
                    continue;
                }
                CodeExercise exercise;
                try (InputStream in = resource.getInputStream()) {
                    exercise = parse(mapper.readTree(in));
                }
                String expected = file.substring(0, file.length() - ".json".length());
                if (!expected.equals(exercise.courseId())) {
                    throw new IllegalStateException("Code exercise " + file + " must have courseId " + expected);
                }
                exercises.add(exercise);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read the code exercises " + pattern, e);
        }
        return exercises;
    }

    /** Exercice depuis le JSON du fichier (champ absent = null : refusé par {@link CodeExercise#problems()}). */
    static CodeExercise parse(JsonNode node) {
        JsonNode fr = node.path("fr");
        List<CodeExercise.Test> tests = new ArrayList<>();
        for (JsonNode test : node.path("tests")) {
            tests.add(new CodeExercise.Test(text(test, "name"), text(test, "code")));
        }
        return new CodeExercise(text(node, "courseId"), text(node, "id"),
                LocalizedText.of(text(node, "title"), text(fr, "title")),
                LocalizedText.of(text(node, "prompt"), text(fr, "prompt")),
                text(node, "starterCode"), text(node, "solution"), tests);
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isTextual() ? value.asText() : null;
    }
}
