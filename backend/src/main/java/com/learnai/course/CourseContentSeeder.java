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

    /** Story #128 : Markdown français ({@code i18n/fr/courses/<courseId>.md}) ; aucun sans ce bean. */
    private com.learnai.i18n.ContentTranslations translations = com.learnai.i18n.ContentTranslations.none();

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setTranslations(com.learnai.i18n.ContentTranslations translations) {
        this.translations = translations;
    }

    /** Contenu du fichier {@code md} avec sa variante française éventuelle (contrôlée : divergence => exception). */
    private CourseContent fromFiles(String id, String md, Map<String, String> french) {
        CourseContent content = CourseContent.fromFile(id, md);
        String fr = french.get(id);
        return fr == null ? content : content.withFrench(fr);
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        if (!enabled) {
            log.info("Course content seeding disabled.");
            return;
        }
        Map<String, String> markdown = readDefault();
        List<String> orphans = translations.texts("courses", "md").keySet().stream()
                .filter(id -> !markdown.containsKey(id))
                .map(id -> "course:" + id + ": no English course content for this French file").toList();
        if (!orphans.isEmpty()) {
            throw new com.learnai.i18n.TranslationConsistency.TranslationMismatchException(orphans);
        }
        load(markdown);
        log.info("Course content loaded for {} courses.", markdown.size());
    }

    /**
     * Story #114 : rend le contenu du cours {@code courseId} à son fichier livré (plus modifié en ligne).
     * @return faux si aucun fichier ne décrit ce cours (rien n'est écrit)
     */
    public boolean revertToFile(String courseId) throws IOException {
        String markdown = readDefault().get(courseId);
        if (markdown == null) {
            return false;
        }
        contentRepository.save(fromFiles(courseId, markdown, translations.texts("courses", "md")));
        catalog.evict();
        return true;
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
     * la base fait foi. Story #114 : si son fichier a changé depuis la version sur laquelle s'appuie la modification
     * en ligne, la nouvelle version est notée ({@code pendingFileSha256}) et signalée (avertissement, administration).
     * Story #115 : sans version de base connue (modifié avant #114), le fichier actuel devient la base
     * ({@code FileVersions.track}) : pas de faux « Newer file ».
     */
    public void load(Map<String, String> markdownByCourse) {
        java.util.Set<String> online = new java.util.HashSet<>(contentRepository.findByEditedOnlineTrue().stream()
                .map(CourseContentRepository.IdOnly::getId).toList());
        List<CourseContent> contents = new ArrayList<>();
        List<String> ignored = new ArrayList<>();
        List<String> adopted = new ArrayList<>();
        Map<String, String> french = translations.texts("courses", "md");
        List<String> untranslated = markdownByCourse.keySet().stream().filter(id -> !french.containsKey(id)).toList();
        if (!french.isEmpty() && !untranslated.isEmpty()) {
            log.warn("{} course(s) have no French content (English served): {}", untranslated.size(), untranslated);
        }
        markdownByCourse.forEach((id, md) -> {
            if (!online.contains(id)) {
                contents.add(fromFiles(id, md, french)); // divergence : exception AVANT toute écriture
                return;
            }
            String sha = com.learnai.roadmap.FileVersions.markdown(md);
            contentRepository.findById(id).ifPresent(stored -> {
                com.learnai.roadmap.FileVersions.Tracking tracking =
                        com.learnai.roadmap.FileVersions.track(stored.getFileSha256(), sha);
                if (tracking.pendingFileSha256() != null) {
                    ignored.add(id);
                }
                if (tracking.baselineAdopted()) {
                    adopted.add(id);
                }
                if (!java.util.Objects.equals(tracking.pendingFileSha256(), stored.getPendingFileSha256())
                        || !java.util.Objects.equals(tracking.fileSha256(), stored.getFileSha256())) {
                    contents.add(stored.withFileTracking(tracking));
                }
            });
        });
        contentRepository.saveAll(contents);
        java.util.Set<String> kept = new java.util.HashSet<>(markdownByCourse.keySet());
        kept.addAll(online);
        contentRepository.deleteByIdNotIn(kept);
        catalog.evict(); // la durée des cours (calculée à partir du contenu) a pu changer
        if (!ignored.isEmpty()) {
            log.warn("{} course content(s) edited online have a NEWER delivered Markdown file, which is not applied: "
                    + "{}. Use \"Go back to the delivered file\" in the content administration to take it.",
                    ignored.size(), ignored);
        }
        if (!adopted.isEmpty()) {
            log.info("{} course content(s) edited online before file versions were recorded now use the current "
                    + "delivered Markdown as their base (not reported as newer): {}", adopted.size(), adopted);
        }
        for (String id : markdownByCourse.keySet()) {
            if (!courseRepository.existsById(id)) {
                log.warn("Course content '{}' does not match any course of the roadmap.", id);
            }
        }
    }
}
