package com.learnai.roadmap;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.support.InMemoryMongo;
import java.time.Clock;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Cache de structure partagé entre instances : une seconde instance (second {@link RoadmapCatalog} sur la même
 * base) qui recharge la structure, ou un incrément manuel de la version après une modification directe en base,
 * vide le cache de l'instance de l'application (intervalle de contrôle à 0 pour le test).
 */
@SpringBootTest(properties = "app.roadmap.cache-check-interval=PT0S")
class RoadmapCatalogSharedVersionIntegrationTest {

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private RoadmapCatalog catalog;

    @Autowired
    private RoadmapRepository roadmapRepository;

    @Autowired
    private StepRepository stepRepository;

    @Autowired
    private CourseRepository courseRepository;

    @Autowired
    private java.util.List<CourseDurations> durations;

    @Autowired
    private StructureVersions versions;

    @Autowired
    private MongoTemplate mongo;

    @Autowired
    private Clock clock;

    @Autowired
    private RoadmapSeeder seeder;

    @AfterEach
    void restore() throws Exception {
        seeder.load(seeder.readDefault());
    }

    private RoadmapCatalog otherInstance() {
        return new RoadmapCatalog(roadmapRepository, stepRepository, courseRepository, durations, versions, clock,
                Duration.ofMinutes(5), Duration.ZERO);
    }

    private void renameDefaultRoadmap(String title) {
        Roadmap current = roadmapRepository.findById(RoadmapService.DEFAULT_ROADMAP_ID).orElseThrow();
        roadmapRepository.save(new Roadmap(current.getId(), title, current.getDescription()));
    }

    private String cachedTitle() {
        return catalog.structure(RoadmapService.DEFAULT_ROADMAP_ID).roadmap().getTitle();
    }

    @Test
    void theStartupSeedersPublishedAVersion() {
        assertThat(versions.current()).isPositive();
        long before = versions.current();
        assertThat(versions.bump()).isEqualTo(before + 1);
        assertThat(versions.current()).isEqualTo(before + 1);
    }

    @Test
    void aStructureChangeByAnotherInstanceIsSeenWithoutWaitingForTheTtl() {
        String original = cachedTitle();
        renameDefaultRoadmap("Changed by instance B");
        assertThat(cachedTitle()).as("direct write without version change: cache kept").isEqualTo(original);

        otherInstance().evict(); // l'instance B a écrit puis publié la nouvelle version
        assertThat(cachedTitle()).isEqualTo("Changed by instance B");
    }

    @Test
    void aDirectDatabaseChangeIsSeenOnceTheVersionIsBumpedByHand() {
        cachedTitle();
        renameDefaultRoadmap("Changed in mongosh");
        // Commande documentée : db.structure_versions.updateOne({_id: "roadmaps"}, {$inc: {version: 1}}, {upsert: true})
        mongo.upsert(Query.query(Criteria.where("_id").is(MongoStructureVersions.ROADMAPS)),
                new Update().inc("version", 1), MongoStructureVersions.COLLECTION);
        assertThat(cachedTitle()).isEqualTo("Changed in mongosh");
    }
}
