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

    @Override
    public void run(ApplicationArguments args) throws IOException {
        if (!enabled) {
            log.info("Roadmap seeding disabled.");
            return;
        }
        List<RoadmapDefinition> definitions = readAll();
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
     */
    public void load(RoadmapDefinition definition) {
        validate(definition);
        String roadmapId = definition.id();

        List<Step> stored = stepRepository.findByRoadmapIdOrderByOrderAsc(roadmapId);
        java.util.Map<String, Step> onlineSteps = new java.util.LinkedHashMap<>();
        stored.stream().filter(Step::isEditedOnline).forEach(st -> onlineSteps.put(st.getId(), st));
        Set<String> onlineCourses = courseRepository.findByRoadmapIdOrderByOrderAsc(roadmapId).stream()
                .filter(Course::isEditedOnline).map(Course::getId).collect(Collectors.toSet());

        List<Step> steps = new ArrayList<>();
        List<Course> courses = new ArrayList<>();
        Set<String> fileStepIds = new HashSet<>();
        int stepOrder = 0;
        for (StepDefinition s : definition.steps()) {
            fileStepIds.add(s.id());
            Step online = onlineSteps.get(s.id());
            steps.add(online != null ? online.with(++stepOrder, online.getPrerequisites())
                    : new Step(s.id(), roadmapId, ++stepOrder, s.title(), s.description(), s.prerequisites()));
            int courseOrder = 0;
            for (CourseDefinition c : s.courses()) {
                courseOrder++;
                if (!onlineCourses.contains(c.id())) {
                    courses.add(new Course(c.id(), roadmapId, s.id(), courseOrder, c.title(), c.summary()));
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
        roadmapRepository.save(new Roadmap(roadmapId, definition.title(), definition.description()));
        stepRepository.saveAll(steps);
        courseRepository.saveAll(courses);
        stepRepository.deleteByRoadmapIdAndIdNotIn(roadmapId, steps.stream().map(Step::getId).toList());
        Set<String> keptCourses = new HashSet<>(onlineCourses);
        courses.forEach(c -> keptCourses.add(c.getId()));
        courseRepository.deleteByRoadmapIdAndIdNotIn(roadmapId, keptCourses);
        catalog.evict(); // la structure en cache est périmée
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
