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

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ExamCatalog.class);

    /** Story #128 : textes français manquants (signalés au démarrage, jamais bloquants). */
    private final java.util.List<String> missingTranslations;

    public ExamCatalog(ObjectMapper objectMapper, ResourcePatternResolver resolver, String pattern)
            throws IOException {
        this(objectMapper, resolver, pattern, com.learnai.i18n.ContentTranslations.none());
    }

    /**
     * {@code translations} (story #128) : fichiers {@code i18n/fr/exams/<courseId>.json} rattachés aux questions
     * après le contrôle de cohérence (divergence => démarrage refusé, avec l'identifiant fautif).
     */
    @org.springframework.beans.factory.annotation.Autowired
    public ExamCatalog(ObjectMapper objectMapper, ResourcePatternResolver resolver,
                       @Value("${app.exams.pattern}") String pattern,
                       com.learnai.i18n.ContentTranslations translations) throws IOException {
        Map<String, ExamDefinition> read = new TreeMap<>();
        for (Resource resource : resolver.getResources(pattern)) {
            String name = resource.getFilename();
            if (name == null || !name.endsWith(".json")) {
                continue;
            }
            String courseId = name.substring(0, name.length() - ".json".length());
            read.put(courseId, read(objectMapper, resource, courseId));
        }
        Map<String, Resource> french = translations.files("exams", "json");
        java.util.List<String> missing = new java.util.ArrayList<>();
        for (String courseId : french.keySet()) {
            if (!read.containsKey(courseId)) {
                throw new com.learnai.i18n.TranslationConsistency.TranslationMismatchException(
                        java.util.List.of("exam:" + courseId + ": no English exam for this French file"));
            }
        }
        for (Map.Entry<String, ExamDefinition> e : read.entrySet()) {
            Resource frFile = french.get(e.getKey());
            ExamTranslations.Merged merged = ExamTranslations.merge("exam:" + e.getKey(), e.getValue().questions(),
                    frFile == null ? null : ExamTranslations.read(objectMapper, frFile).questions());
            missing.addAll(merged.report().missing());
            e.setValue(new ExamDefinition(e.getKey(), merged.questions()));
        }
        if (!french.isEmpty() && !missing.isEmpty()) {
            log.warn("Exams: {} French text(s) missing (English served): {}", missing.size(),
                    missing.size() > 20 ? missing.subList(0, 20) + "…" : missing);
        }
        this.missingTranslations = java.util.List.copyOf(missing);
        this.exams = Collections.unmodifiableMap(read);
    }

    /** Textes français manquants constatés au chargement (story #128). */
    public java.util.List<String> missingTranslations() {
        return missingTranslations;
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
