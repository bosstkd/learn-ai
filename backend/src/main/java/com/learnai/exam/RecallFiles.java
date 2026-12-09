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

    public RecallFiles(ObjectMapper objectMapper, ResourcePatternResolver resolver, ExamCatalog exams,
                       String pattern) throws IOException {
        this(objectMapper, resolver, exams, pattern, com.learnai.i18n.ContentTranslations.none());
    }

    /**
     * {@code translations} (story #128) : fichiers {@code i18n/fr/recall/<courseId>.json} (même format) rattachés aux
     * questions après le contrôle de cohérence ({@link ExamTranslations#merge} : divergence => démarrage refusé).
     */
    @Autowired
    public RecallFiles(ObjectMapper objectMapper, ResourcePatternResolver resolver, ExamCatalog exams,
                       @Value("${app.recall.pattern:classpath*:recall/*.json}") String pattern,
                       com.learnai.i18n.ContentTranslations translations) throws IOException {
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
        Map<String, Resource> french = translations.files("recall", "json");
        List<String> orphans = french.keySet().stream().filter(id -> !read.containsKey(id))
                .map(id -> "recall:" + id + ": no English recall questions for this French file").toList();
        if (!orphans.isEmpty()) {
            throw new com.learnai.i18n.TranslationConsistency.TranslationMismatchException(orphans);
        }
        french.forEach((courseId, resource) -> read.put(courseId, ExamTranslations.merge("recall:" + courseId,
                read.get(courseId), read(objectMapper, resource).questions()).questions()));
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
