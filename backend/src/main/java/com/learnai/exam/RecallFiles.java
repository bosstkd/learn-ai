package com.learnai.exam;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.exam.ExamDefinition.Question;
import com.learnai.exam.RecallBank.RecallFile;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Component;

/**
 * Story #111 : banque de rappel LIVRÉE (fichiers {@code RECALL_PATTERN}, défaut {@code classpath*:recall/*.json}),
 * source éditoriale relue avec le cours (registre {@code course-reviews.json}). Lue et validée au démarrage
 * ({@link RecallBank#validate}) puis IMPORTÉE en base par {@link RecallBankSeeder} ; les apprenants sont servis
 * depuis la base ({@link RecallBank}). Sert aussi à la relecture experte ({@link ExpertReviewService}), qui porte
 * sur la version livrée.
 */
@Component
public class RecallFiles {

    private final Map<String, List<Question>> questions;

    @Autowired
    public RecallFiles(ObjectMapper objectMapper, ResourcePatternResolver resolver, ExamCatalog exams,
                       @Value("${app.recall.pattern:classpath*:recall/*.json}") String pattern) throws IOException {
        Map<String, List<Question>> read = new TreeMap<>();
        for (Resource resource : resolver.getResources(pattern)) {
            String name = resource.getFilename();
            if (name == null || !name.endsWith(".json")) {
                continue;
            }
            String courseId = name.substring(0, name.length() - ".json".length());
            RecallFile file = read(objectMapper, resource);
            RecallBank.validate(file, courseId, exams.find(courseId).orElse(null));
            read.put(courseId, List.copyOf(file.questions()));
        }
        this.questions = Collections.unmodifiableMap(read);
    }

    /** Fichiers donnés (tests). */
    public RecallFiles(Map<String, List<Question>> questions) {
        this.questions = Collections.unmodifiableMap(new TreeMap<>(questions));
    }

    private static RecallFile read(ObjectMapper objectMapper, Resource resource) {
        try (InputStream in = resource.getInputStream()) {
            return objectMapper.readValue(in, RecallFile.class);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read recall questions " + resource, e);
        }
    }

    /** Questions livrées du cours (vide sans fichier). */
    public List<Question> find(String courseId) {
        return questions.getOrDefault(courseId, List.of());
    }

    /** Le cours a-t-il un fichier de rappel livré ? */
    public boolean has(String courseId) {
        return questions.containsKey(courseId);
    }

    /** Fichiers par cours (tri alphabétique). */
    public Map<String, List<Question>> all() {
        return questions;
    }
}
