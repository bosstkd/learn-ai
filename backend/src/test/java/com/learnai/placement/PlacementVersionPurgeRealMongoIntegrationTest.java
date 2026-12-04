package com.learnai.placement;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.support.RealMongo;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Purge des versions du questionnaire ({@link PlacementQuestionnaireRegistry#purgeUnused()}) sur un VRAI MongoDB
 * (story #89) : {@code findDistinct} sur {@code placement_results.questionnaireVersion} (valeurs nulles, champ
 * absent, beaucoup de résultats pour peu de versions) et {@code remove} combinant {@code $nin} et une date BSON.
 * Ignoré sans Docker ni serveur externe ; exécuté par la CI et par scripts/real-mongo-tests.sh.
 */
@EnabledIf("com.learnai.support.RealMongo#available")
@SpringBootTest
class PlacementVersionPurgeRealMongoIntegrationTest {

    private static final String REFERENCED = "00000000000000a1";
    private static final String UNREFERENCED = "00000000000000a2";
    private static final String RECENTLY_RETIRED = "00000000000000a3";
    private static final String AT_THE_LIMIT = "00000000000000a4";
    private static final Instant LONG_AGO = Instant.now().minus(Duration.ofDays(400));

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        RealMongo.register(registry);
    }

    @Autowired
    private PlacementQuestionnaireRegistry registry;

    @Autowired
    private PlacementQuestionnaires questionnaires;

    @Autowired
    private PlacementQuestionnaireVersionRepository versions;

    @Autowired
    private MongoTemplate mongo;

    @BeforeEach
    @AfterEach
    void clean() {
        mongo.getCollection("placement_results").deleteMany(new Document());
        versions.deleteAll();
        registry.registerCurrent();
    }

    private void version(String id, Instant retiredAt) {
        versions.insert(new PlacementQuestionnaireVersion(id, questionnaires.defaultQuestionnaire().definition(),
                LONG_AGO, retiredAt));
    }

    @Test
    void onlyRetiredAndUnreferencedVersionsOlderThanTheRetentionAreRemoved() {
        version(REFERENCED, LONG_AGO);
        version(UNREFERENCED, LONG_AGO);
        version(RECENTLY_RETIRED, Instant.now().minus(Duration.ofDays(2)));
        version(AT_THE_LIMIT, Instant.now().minus(Duration.ofDays(31)));
        // Beaucoup de résultats pour une seule version, + valeurs nulles et champ absent (anciens résultats).
        List<Document> results = new ArrayList<>();
        for (int i = 0; i < 500; i++) {
            results.add(new Document("_id", "u" + i + "|ai-engineer").append("questionnaireVersion", REFERENCED));
        }
        results.add(new Document("_id", "legacy-null|ai-engineer").append("questionnaireVersion", null));
        results.add(new Document("_id", "legacy-absent|ai-engineer"));
        mongo.getCollection("placement_results").insertMany(results);

        assertThat(registry.purgeUnused()).isEqualTo(2);

        assertThat(versions.existsById(REFERENCED)).isTrue();
        assertThat(versions.existsById(UNREFERENCED)).isFalse();
        assertThat(versions.existsById(AT_THE_LIMIT)).isFalse(); // retirée depuis plus de P30D
        assertThat(versions.existsById(RECENTLY_RETIRED)).isTrue();
        assertThat(versions.existsById(questionnaires.defaultQuestionnaire().version())).isTrue();
        assertThat(registry.purgeUnused()).isZero(); // idempotente
    }

    @Test
    void retirementIsMarkedWithABsonDateAndLiftedWhenTheVersionIsCurrentAgain() {
        String current = questionnaires.defaultQuestionnaire().version();
        versions.deleteById(current);
        version(current, LONG_AGO); // version courante marquée retirée à tort
        versions.insert(new PlacementQuestionnaireVersion(UNREFERENCED,
                questionnaires.defaultQuestionnaire().definition(), LONG_AGO)); // vient de cesser d'être courante

        assertThat(registry.purgeUnused()).isZero();

        Document stored = mongo.getCollection("placement_questionnaires")
                .find(new Document("_id", UNREFERENCED)).first();
        assertThat(stored.get("retiredAt")).isInstanceOf(java.util.Date.class);
        assertThat(mongo.getCollection("placement_questionnaires").find(new Document("_id", current)).first()
                .get("retiredAt")).isNull();
    }
}
