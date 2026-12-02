package com.learnai.roadmap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.roadmap.RoadmapDefinition.CourseDefinition;
import com.learnai.roadmap.RoadmapDefinition.StepDefinition;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

/**
 * Script d'initialisation : charge la roadmap de base (fichier JSON du classpath) au démarrage.
 * Idempotent : les documents sont insérés ou mis à jour par leur slug ; les étapes et cours retirés du
 * fichier sont supprimés. La progression des apprenants (référencée par slug de cours) est conservée.
 * Désactivable avec {@code ROADMAP_SEED=false}.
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
    private final Resource source;
    private final boolean enabled;

    public RoadmapSeeder(RoadmapRepository roadmapRepository, StepRepository stepRepository,
                         CourseRepository courseRepository, ObjectMapper objectMapper, RoadmapCatalog catalog,
                         @Value("${app.roadmap.seed-file}") Resource source,
                         @Value("${app.roadmap.seed-enabled}") boolean enabled) {
        this.roadmapRepository = roadmapRepository;
        this.stepRepository = stepRepository;
        this.courseRepository = courseRepository;
        this.objectMapper = objectMapper;
        this.catalog = catalog;
        this.source = source;
        this.enabled = enabled;
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        if (!enabled) {
            log.info("Roadmap seeding disabled.");
            return;
        }
        RoadmapDefinition definition = readDefault();
        load(definition);
        log.info("Roadmap '{}' loaded: {} steps, {} courses.", definition.id(), definition.steps().size(),
                definition.steps().stream().mapToInt(s -> s.courses().size()).sum());
    }

    public RoadmapDefinition readDefault() throws IOException {
        try (InputStream in = source.getInputStream()) {
            return objectMapper.readValue(in, RoadmapDefinition.class);
        }
    }

    /** Insère ou met à jour la roadmap ; l'ordre des étapes et des cours est celui du fichier. */
    public void load(RoadmapDefinition definition) {
        validate(definition);
        String roadmapId = definition.id();

        List<Step> steps = new ArrayList<>();
        List<Course> courses = new ArrayList<>();
        int stepOrder = 0;
        for (StepDefinition s : definition.steps()) {
            steps.add(new Step(s.id(), roadmapId, ++stepOrder, s.title(), s.description(), s.prerequisites()));
            int courseOrder = 0;
            for (CourseDefinition c : s.courses()) {
                courses.add(new Course(c.id(), roadmapId, s.id(), ++courseOrder, c.title(), c.summary()));
            }
        }
        PrerequisiteGraph.of(steps); // rejette un prérequis inconnu, postérieur ou circulaire avant toute écriture
        roadmapRepository.save(new Roadmap(roadmapId, definition.title(), definition.description()));
        stepRepository.saveAll(steps);
        courseRepository.saveAll(courses);
        stepRepository.deleteByRoadmapIdAndIdNotIn(roadmapId, steps.stream().map(Step::getId).toList());
        courseRepository.deleteByRoadmapIdAndIdNotIn(roadmapId, courses.stream().map(Course::getId).toList());
        catalog.evict(); // la structure en cache est périmée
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
