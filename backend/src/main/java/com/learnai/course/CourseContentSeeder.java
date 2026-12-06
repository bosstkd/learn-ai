package com.learnai.course;

import com.learnai.roadmap.CourseRepository;
import com.learnai.roadmap.RoadmapCatalog;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Component;

/**
 * Charge le contenu des cours au démarrage, après la roadmap : un fichier Markdown par cours
 * ({@code courses/<id-du-cours>.md}), découpé en sections par {@link CourseMarkdown}.
 * Idempotent (upsert par slug, suppression des contenus dont le fichier a disparu). Un fichier invalide
 * (section trop longue...) fait échouer le démarrage. Désactivé avec {@code ROADMAP_SEED=false}.
 */
@Component
@Order(2)
public class CourseContentSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(CourseContentSeeder.class);

    private final CourseContentRepository contentRepository;
    private final CourseRepository courseRepository;
    private final RoadmapCatalog catalog;
    private final ResourcePatternResolver resolver;
    private final String pattern;
    private final boolean enabled;

    public CourseContentSeeder(CourseContentRepository contentRepository, CourseRepository courseRepository,
                               RoadmapCatalog catalog, ResourcePatternResolver resolver,
                               @Value("${app.courses.content-pattern}") String pattern,
                               @Value("${app.roadmap.seed-enabled}") boolean enabled) {
        this.contentRepository = contentRepository;
        this.courseRepository = courseRepository;
        this.catalog = catalog;
        this.resolver = resolver;
        this.pattern = pattern;
        this.enabled = enabled;
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        if (!enabled) {
            log.info("Course content seeding disabled.");
            return;
        }
        Map<String, String> markdown = readDefault();
        load(markdown);
        log.info("Course content loaded for {} courses.", markdown.size());
    }

    /** Markdown de chaque cours, indexé par identifiant de cours (nom du fichier sans {@code .md}). */
    public Map<String, String> readDefault() throws IOException {
        Map<String, String> byCourse = new TreeMap<>();
        for (Resource resource : resolver.getResources(pattern)) {
            String name = Objects.requireNonNull(resource.getFilename());
            try (InputStream in = resource.getInputStream()) {
                byCourse.put(name.substring(0, name.length() - ".md".length()),
                        new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return byCourse;
    }

    /**
     * Story #30 : un contenu modifié en ligne ({@code editedOnline}, administration) n'est ni remplacé ni supprimé :
     * la base fait foi.
     */
    public void load(Map<String, String> markdownByCourse) {
        java.util.Set<String> online = new java.util.HashSet<>(contentRepository.findByEditedOnlineTrue().stream()
                .map(CourseContentRepository.IdOnly::getId).toList());
        List<CourseContent> contents = new ArrayList<>();
        markdownByCourse.forEach((id, md) -> {
            if (!online.contains(id)) {
                contents.add(CourseContent.of(id, md, false));
            }
        });
        contentRepository.saveAll(contents);
        java.util.Set<String> kept = new java.util.HashSet<>(markdownByCourse.keySet());
        kept.addAll(online);
        contentRepository.deleteByIdNotIn(kept);
        catalog.evict(); // la durée des cours (calculée à partir du contenu) a pu changer
        for (String id : markdownByCourse.keySet()) {
            if (!courseRepository.existsById(id)) {
                log.warn("Course content '{}' does not match any course of the roadmap.", id);
            }
        }
    }
}
