package com.learnai.exam;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Component;

/**
 * Examens des cours, lus et validés au démarrage ({@code EXAM_PATTERN}, défaut {@code classpath*:exams/*.json}) :
 * un fichier par cours, nommé d'après l'identifiant du cours. Un fichier invalide fait échouer le démarrage.
 */
@Component
public class ExamCatalog {

    private final Map<String, ExamDefinition> exams;

    public ExamCatalog(ObjectMapper objectMapper, ResourcePatternResolver resolver,
                       @Value("${app.exams.pattern}") String pattern) throws IOException {
        Map<String, ExamDefinition> read = new TreeMap<>();
        for (Resource resource : resolver.getResources(pattern)) {
            String name = resource.getFilename();
            if (name == null || !name.endsWith(".json")) {
                continue;
            }
            String courseId = name.substring(0, name.length() - ".json".length());
            read.put(courseId, read(objectMapper, resource, courseId));
        }
        this.exams = Collections.unmodifiableMap(read);
    }

    static ExamDefinition read(ObjectMapper objectMapper, Resource resource, String courseId) {
        try (InputStream in = resource.getInputStream()) {
            ExamDefinition exam = objectMapper.readValue(in, ExamDefinition.class);
            exam.validate(courseId);
            return exam;
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read exam " + resource, e);
        }
    }

    public Optional<ExamDefinition> find(String courseId) {
        return Optional.ofNullable(exams.get(courseId));
    }

    /** Examens par identifiant de cours (tri alphabétique). */
    public Map<String, ExamDefinition> all() {
        return exams;
    }
}
