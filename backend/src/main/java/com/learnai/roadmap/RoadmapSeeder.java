package com.learnai.roadmap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.roadmap.RoadmapDefinition.CourseDefinition;
import com.learnai.roadmap.RoadmapDefinition.StepDefinition;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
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
 * Script d'initialisation : charge au démarrage toutes les roadmaps du motif {@code ROADMAP_SEED_PATTERN}
 * (défaut {@code classpath*:roadmap/*.json}, un fichier JSON par roadmap ; ancien nom {@code ROADMAP_SEED_FILE}
 * accepté). Ajouter une roadmap = déposer son fichier (avec le contenu et l'examen de chacun de ses cours).
 * Avant toute écriture, l'ensemble est vérifié : roadmap par défaut présente, identifiants de roadmap, d'étape et
 * de cours uniques sur l'ensemble des fichiers (ce sont les {@code _id} des documents).
 * Idempotent : les documents sont insérés ou mis à jour par leur slug ; les étapes et cours retirés d'un fichier
 * sont supprimés ; une roadmap dont le fichier a disparu est supprimée avec ses étapes et ses cours
 * ({@link #pruneRemoved}, {@code ROADMAP_PRUNE_REMOVED=false} = conservée avec un avertissement). La progression
 * des apprenants (référencée par slug de cours : progression, tentatives d'examen, positionnement) est conservée :
 * elle réapparaît si la roadmap est remise. Désactivable avec {@code ROADMAP_SEED=false}.
 */
@Component
@Order(1)
public class RoadmapSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(RoadmapSeeder.class);

    private final RoadmapRepository roadmapRepository;
    private final StepRepository stepRepository;
    private final CourseRepository courseRepository;
    private final ObjectMapper objectMapper;
    private final RoadmapCatalog catalog;
    private final ResourcePatternResolver resolver;
    private final String pattern;
    private final boolean enabled;
    private final boolean pruneRemoved;

    public RoadmapSeeder(RoadmapRepository roadmapRepository, StepRepository stepRepository,
                         CourseRepository courseRepository, ObjectMapper objectMapper, RoadmapCatalog catalog,
                         ResourcePatternResolver resolver,
                         @Value("${app.roadmap.seed-pattern}") String pattern,
                         @Value("${app.roadmap.seed-enabled}") boolean enabled,
                         @Value("${app.roadmap.prune-removed:true}") boolean pruneRemoved) {
        this.roadmapRepository = roadmapRepository;
        this.stepRepository = stepRepository;
        this.courseRepository = courseRepository;
        this.objectMapper = objectMapper;
        this.catalog = catalog;
        this.resolver = resolver;
        this.pattern = pattern;
        this.enabled = enabled;
        this.pruneRemoved = pruneRemoved;
    }

    /** Story #128 : variantes françaises ({@code i18n/fr/roadmap/<roadmapId>.json}) ; aucune sans ce bean. */
    private com.learnai.i18n.ContentTranslations translations = com.learnai.i18n.ContentTranslations.none();

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setTranslations(com.learnai.i18n.ContentTranslations translations) {
        this.translations = translations;
    }

    /** Textes français de la roadmap {@code definition}, contrôlés contre l'anglais (story #128). */
    RoadmapTranslations.Texts frenchOf(RoadmapDefinition definition) {
        String text = translations.texts("roadmap", "json").get(definition.id());
        if (text == null) {
            return RoadmapTranslations.Texts.none();
        }
        try {
            RoadmapTranslations.Texts texts = RoadmapTranslations.of(definition,
                    objectMapper.readValue(text, RoadmapDefinition.class));
            if (!texts.report().missing().isEmpty()) {
                log.warn("Roadmap '{}': {} French text(s) missing (English served): {}", definition.id(),
                        texts.report().missing().size(), texts.report().missing());
            }
            return texts;
        } catch (IOException e) {
            throw new java.io.UncheckedIOException("Cannot read French roadmap " + definition.id(), e);
        }
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        if (!enabled) {
            log.info("Roadmap seeding disabled.");
            return;
        }
        List<RoadmapDefinition> definitions = readAll();
        Set<String> known = definitions.stream().map(RoadmapDefinition::id).collect(Collectors.toSet());
        List<String> orphans = translations.texts("roadmap", "json").keySet().stream()
                .filter(id -> !known.contains(id)).map(id -> "roadmap:" + id + ": no English roadmap for this French file")
                .toList();
        if (!orphans.isEmpty()) {
            throw new com.learnai.i18n.TranslationConsistency.TranslationMismatchException(orphans);
        }
        for (RoadmapDefinition definition : definitions) {
            load(definition);
            log.info("Roadmap '{}' loaded: {} steps, {} courses.", definition.id(), definition.steps().size(),
                    definition.steps().stream().mapToInt(s -> s.courses().size()).sum());
        }
        Set<String> loaded = definitions.stream().map(RoadmapDefinition::id).collect(Collectors.toSet());
        if (pruneRemoved) {
            pruneRemoved(loaded).forEach(id ->
                    log.warn("Roadmap '{}' is in no seed file any more: removed with its steps and courses.", id));
        } else {
            removedRoadmaps(loaded).forEach(id -> log.warn("Roadmap '{}' is in the database but in no seed file: "
                    + "kept as is (ROADMAP_PRUNE_REMOVED=false).", id));
        }
    }

    /** Roadmaps présentes en base mais absentes de {@code kept} (triées). */
    List<String> removedRoadmaps(Set<String> kept) {
        return roadmapRepository.findAll().stream().map(Roadmap::getId).filter(id -> !kept.contains(id))
                .sorted().toList();
    }

    /**
     * Supprime les roadmaps absentes de {@code kept} (leurs cours, leurs étapes, puis la roadmap : une interruption
     * laisse une roadmap reprise au démarrage suivant). La roadmap par défaut n'est jamais supprimée. Les données
     * des apprenants ne sont pas touchées.
     * @return identifiants des roadmaps supprimées
     */
    public List<String> pruneRemoved(Set<String> kept) {
        if (!kept.contains(RoadmapService.DEFAULT_ROADMAP_ID)) {
            throw new IllegalArgumentException("Refusing to remove roadmaps: the default roadmap '"
                    + RoadmapService.DEFAULT_ROADMAP_ID + "' is not among the kept ones.");
        }
        List<String> removed = removedRoadmaps(kept);
        for (String id : removed) {
            courseRepository.deleteByRoadmapIdAndIdNotIn(id, List.of());
            stepRepository.deleteByRoadmapIdAndIdNotIn(id, List.of());
            roadmapRepository.deleteById(id);
        }
        if (!removed.isEmpty()) {
            catalog.evict(); // la structure en cache est périmée (toutes instances)
        }
        return removed;
    }

    /**
     * Lit toutes les roadmaps du motif, triées par identifiant, et vérifie leur cohérence d'ensemble
     * ({@link #checkTogether}) sans rien écrire.
     */
    public List<RoadmapDefinition> readAll() throws IOException {
        List<RoadmapDefinition> definitions = new ArrayList<>();
        for (Resource resource : resolver.getResources(pattern)) {
            try (InputStream in = resource.getInputStream()) {
                definitions.add(objectMapper.readValue(in, RoadmapDefinition.class));
            }
        }
        definitions.sort(Comparator.comparing(RoadmapDefinition::id, Comparator.nullsFirst(Comparator.naturalOrder())));
        checkTogether(definitions);
        return definitions;
    }

    /** Roadmap par défaut ({@link RoadmapService#DEFAULT_ROADMAP_ID}) telle que décrite par les fichiers. */
    public RoadmapDefinition readDefault() throws IOException {
        return readAll().stream().filter(d -> RoadmapService.DEFAULT_ROADMAP_ID.equals(d.id())).findFirst()
                .orElseThrow();
    }

    /**
     * Vérifie un ensemble de fichiers : chaque roadmap valide, roadmap par défaut présente, identifiants de
     * roadmap, d'étape et de cours uniques sur l'ensemble.
     */
    static void checkTogether(List<RoadmapDefinition> definitions) {
        Set<String> ids = new HashSet<>();
        for (RoadmapDefinition d : definitions) {
            validate(d);
            if (!ids.add("roadmap:" + d.id())) {
                throw new IllegalArgumentException("Two seed files define the roadmap: " + d.id());
            }
            for (StepDefinition s : d.steps()) {
                if (!ids.add("step:" + s.id())) {
                    throw new IllegalArgumentException("Step '" + s.id() + "' is defined in several roadmaps.");
                }
                for (CourseDefinition c : s.courses()) {
                    if (!ids.add("course:" + c.id())) {
                        throw new IllegalArgumentException("Course '" + c.id() + "' is defined in several roadmaps.");
                    }
                }
            }
        }
        if (!ids.contains("roadmap:" + RoadmapService.DEFAULT_ROADMAP_ID)) {
            throw new IllegalArgumentException("No seed file defines the default roadmap '"
                    + RoadmapService.DEFAULT_ROADMAP_ID + "'.");
        }
    }

    /**
     * Insère ou met à jour la roadmap ; l'ordre des étapes et des cours est celui du fichier.
     * Story #30 : les étapes et cours GÉRÉS EN LIGNE ({@code editedOnline}, administration) ne sont ni remplacés ni
     * supprimés : la base fait foi. Une étape des fichiers modifiée en ligne garde son rang dans le fichier ; une
     * étape créée en ligne est placée après celles du fichier (ordre relatif conservé) ; un prérequis d'une étape en
     * ligne qui ne désigne plus une étape antérieure est retiré (avertissement) plutôt que de bloquer le démarrage.
     * Story #114 : une NOUVELLE version du fichier d'un élément géré en ligne n'est plus ignorée en silence : elle est
     * notée ({@code pendingFileSha256}, avertissement, signalée dans l'administration qui peut rendre la main au
     * fichier) ; les rangs des cours de chaque étape sont RENUMÉROTÉS ({@link #rankCourses}) : cours des fichiers
     * dans l'ordre du fichier, puis cours créés (ou déplacés) en ligne : jamais deux cours au même rang.
     * Story #115 : un élément modifié en ligne SANS version de fichier connue (antérieur à #114) prend le fichier
     * actuel pour base ({@link FileVersions#track}) au lieu d'être signalé « Newer file ».
     */
    public void load(RoadmapDefinition definition) {
        validate(definition);
        String roadmapId = definition.id();
        RoadmapTranslations.Texts french = frenchOf(definition); // divergence => rien n'est écrit

        List<Step> stored = stepRepository.findByRoadmapIdOrderByOrderAsc(roadmapId);
        java.util.Map<String, Step> onlineSteps = new java.util.LinkedHashMap<>();
        stored.stream().filter(Step::isEditedOnline).forEach(st -> onlineSteps.put(st.getId(), st));
        java.util.Map<String, Course> onlineCourses = new java.util.LinkedHashMap<>();
        courseRepository.findByRoadmapIdOrderByOrderAsc(roadmapId).stream().filter(Course::isEditedOnline)
                .forEach(c -> onlineCourses.put(c.getId(), c));

        List<Step> steps = new ArrayList<>();
        List<Course> fileSequence = new ArrayList<>();
        Set<String> fileStepIds = new HashSet<>();
        Set<String> fileCourseIds = new HashSet<>();
        List<String> ignoredFileVersions = new ArrayList<>();
        List<String> adoptedBaselines = new ArrayList<>();
        int stepOrder = 0;
        for (StepDefinition s : definition.steps()) {
            fileStepIds.add(s.id());
            String stepSha = FileVersions.step(s.title(), s.description(), s.prerequisites());
            Step online = onlineSteps.get(s.id());
            if (online != null) {
                FileVersions.Tracking tracking = FileVersions.track(online.getFileSha256(), stepSha);
                if (tracking.pendingFileSha256() != null) {
                    ignoredFileVersions.add("step " + s.id());
                }
                if (tracking.baselineAdopted()) {
                    adoptedBaselines.add("step " + s.id());
                }
                steps.add(online.withFileTracking(tracking).with(++stepOrder, online.getPrerequisites()));
            } else {
                steps.add(Step.fromFile(s.id(), roadmapId, ++stepOrder, s.title(), s.description(), s.prerequisites(),
                        stepSha).withFrench(french.title("step:" + s.id()), french.description("step:" + s.id())));
            }
            int courseOrder = 0;
            for (CourseDefinition c : s.courses()) {
                courseOrder++;
                fileCourseIds.add(c.id());
                String courseSha = FileVersions.course(s.id(), c.title(), c.summary());
                Course onlineCourse = onlineCourses.get(c.id());
                if (onlineCourse != null) {
                    FileVersions.Tracking tracking = FileVersions.track(onlineCourse.getFileSha256(), courseSha);
                    if (tracking.pendingFileSha256() != null) {
                        ignoredFileVersions.add("course " + c.id());
                    }
                    if (tracking.baselineAdopted()) {
                        adoptedBaselines.add("course " + c.id());
                    }
                    fileSequence.add(onlineCourse.withFileTracking(tracking));
                } else {
                    fileSequence.add(Course.fromFile(c.id(), roadmapId, s.id(), courseOrder, c.title(), c.summary(),
                            courseSha).withFrench(french.title("course:" + c.id()),
                            french.description("course:" + c.id())));
                }
            }
        }
        for (Step online : onlineSteps.values()) {
            if (!fileStepIds.contains(online.getId())) {
                steps.add(online.with(++stepOrder, online.getPrerequisites()));
            }
        }
        steps = withoutDanglingOnlinePrerequisites(steps);
        PrerequisiteGraph.of(steps); // rejette un prérequis inconnu, postérieur ou circulaire avant toute écriture
        List<Course> others = onlineCourses.values().stream().filter(c -> !fileCourseIds.contains(c.getId())).toList();
        List<Course> courses = rankCourses(fileSequence, others);
        if (!ignoredFileVersions.isEmpty()) {
            log.warn("Roadmap '{}': {} element(s) managed online have a NEWER version in the delivered files, which is "
                    + "not applied: {}. Compare them in the content administration and use \"Go back to the delivered "
                    + "file\" to take the file version.", roadmapId, ignoredFileVersions.size(), ignoredFileVersions);
        }
        if (!adoptedBaselines.isEmpty()) {
            log.info("Roadmap '{}': {} element(s) edited online before file versions were recorded now use the "
                    + "current delivered file as their base (not reported as newer): {}", roadmapId,
                    adoptedBaselines.size(), adoptedBaselines);
        }
        roadmapRepository.save(Roadmap.localized(roadmapId,
                com.learnai.i18n.LocalizedText.of(definition.title(), french.title("roadmap")),
                com.learnai.i18n.LocalizedText.of(definition.description(), french.description("roadmap"))));
        stepRepository.saveAll(steps);
        courseRepository.saveAll(courses);
        stepRepository.deleteByRoadmapIdAndIdNotIn(roadmapId, steps.stream().map(Step::getId).toList());
        courseRepository.deleteByRoadmapIdAndIdNotIn(roadmapId, courses.stream().map(Course::getId).toList());
        catalog.evict(); // la structure en cache est périmée
    }

    /**
     * Rangs des cours (pur, story #114) : dans chaque étape, d'abord les cours décrits par le fichier
     * ({@code fileSequence}, ordre du fichier, y compris ceux modifiés en ligne restés dans cette étape), puis les
     * autres cours ({@code others} : créés en ligne, ou déplacés en ligne dans l'étape), par rang enregistré puis
     * identifiant ; numérotés 1, 2, 3... sans doublon. L'étape d'un cours est la sienne ({@code stepId}), qui peut
     * différer de celle du fichier pour un cours déplacé en ligne.
     */
    static List<Course> rankCourses(List<Course> fileSequence, List<Course> others) {
        java.util.Map<String, List<Course>> byStep = new java.util.LinkedHashMap<>();
        fileSequence.forEach(c -> byStep.computeIfAbsent(c.getStepId(), k -> new ArrayList<>()).add(c));
        others.stream().sorted(Comparator.comparingInt(Course::getOrder).thenComparing(Course::getId))
                .forEach(c -> byStep.computeIfAbsent(c.getStepId(), k -> new ArrayList<>()).add(c));
        List<Course> ranked = new ArrayList<>();
        byStep.values().forEach(list -> {
            for (int i = 0; i < list.size(); i++) {
                Course c = list.get(i);
                ranked.add(c.getOrder() == i + 1 ? c : c.withOrder(i + 1));
            }
        });
        return ranked;
    }

    /** Prérequis des étapes gérées en ligne réduits aux étapes antérieures (pur ; les étapes des fichiers intactes). */
    static List<Step> withoutDanglingOnlinePrerequisites(List<Step> ordered) {
        List<Step> result = new ArrayList<>();
        Set<String> earlier = new HashSet<>();
        for (Step step : ordered) {
            List<String> declared = step.getPrerequisites();
            if (step.isEditedOnline() && declared != null && !earlier.containsAll(declared)) {
                List<String> kept = declared.stream().filter(earlier::contains).distinct().toList();
                log.warn("Step '{}' (managed online) required {} : prerequisites that are no longer earlier steps "
                        + "removed, kept {}.", step.getId(), declared, kept);
                step = step.with(step.getOrder(), kept);
            }
            result.add(step);
            earlier.add(step.getId());
        }
        return result;
    }

    private static void validate(RoadmapDefinition d) {
        if (isBlank(d.id()) || isBlank(d.title()) || d.steps() == null || d.steps().isEmpty()) {
            throw new IllegalArgumentException("Roadmap definition requires an id, a title and steps.");
        }
        Set<String> ids = new HashSet<>();
        for (StepDefinition s : d.steps()) {
            if (isBlank(s.id()) || isBlank(s.title()) || s.courses() == null || s.courses().isEmpty()
                    || !ids.add("step:" + s.id())) {
                throw new IllegalArgumentException("Invalid or duplicate step: " + s.id());
            }
            for (CourseDefinition c : s.courses()) {
                if (isBlank(c.id()) || isBlank(c.title()) || !ids.add("course:" + c.id())) {
                    throw new IllegalArgumentException("Invalid or duplicate course: " + c.id());
                }
                if (c.durationMinutes() != null) {
                    throw new IllegalArgumentException("Course '" + c.id() + "': remove durationMinutes, the"
                            + " duration of a course is computed from its content (reading time).");
                }
            }
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
