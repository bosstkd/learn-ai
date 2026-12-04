package com.learnai.placement;

import static com.learnai.placement.PlacementAnswers.answers;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.placement.PlacementDefinition.GoalOption;
import com.learnai.placement.PlacementDefinition.GoalQuestion;
import com.learnai.placement.PlacementDefinition.Level;
import com.learnai.support.InMemoryMongo;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Questionnaire versionné en base : un résultat s'affiche avec les libellés de la version qu'il a passée, même
 * après modification du fichier JSON (nouvelle version).
 */
@SpringBootTest
class PlacementVersioningIntegrationTest {

    private static final String USER = "0123456789abcdef0123abcd";
    private static final String OLD_VERSION = "0000000000000001";
    private static final String OTHER_VERSION = "0000000000000002";

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private PlacementQuestionnaires questionnaires;

    private PlacementQuestionnaire questionnaire;

    @Autowired
    private PlacementQuestionnaireRegistry registry;

    @Autowired
    private PlacementQuestionnaireVersionRepository versions;

    @Autowired
    private PlacementResultRepository results;

    @Autowired
    private PlacementService placementService;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void clean() {
        questionnaire = questionnaires.defaultQuestionnaire();
        results.deleteAll();
        versions.deleteById(OLD_VERSION);
        versions.deleteById(OTHER_VERSION);
        registry.registerCurrent();
    }

    /** Ancienne version : identifiants de niveau et d'objectif qui n'existent plus dans le fichier courant. */
    private PlacementDefinition oldDefinition() {
        PlacementDefinition current = questionnaire.definition();
        List<Level> levels = new ArrayList<>(current.levels());
        levels.set(1, new Level("OLD-LEVEL", "Old level title", "Old level description"));
        GoalQuestion goal = current.goalQuestion();
        List<GoalOption> options = new ArrayList<>(goal.options());
        options.add(new GoalOption("old-goal", "Old goal label", "Old focus"));
        return new PlacementDefinition(current.id(), current.title(),
                new GoalQuestion(goal.id(), goal.prompt(), goal.estimatedSeconds(), options), current.domains(), levels);
    }

    private PlacementResult result(String version, String levelId, String levelTitle, String goalId) {
        return new PlacementResult(PlacementResult.key(USER, null), "ai-engineer-placement", version, Map.of(), goalId, levelId, levelTitle,
                List.of(), List.of(), null, Instant.parse("2026-01-01T00:00:00Z"), null);
    }

    @Test
    void theCurrentVersionIsStoredAtStartupOnceAndReadsBackIdentical() {
        assertThat(questionnaire.version()).matches("[0-9a-f]{16}");
        PlacementQuestionnaireVersion stored = versions.findById(questionnaire.version()).orElseThrow();
        assertThat(stored.definition()).isEqualTo(questionnaire.definition());
        assertThat(registry.registerCurrent()).isFalse();
    }

    @Test
    void theVersionIsAFingerprintOfTheContent() {
        PlacementDefinition current = questionnaire.definition();
        assertThat(PlacementQuestionnaire.versionOf(objectMapper, current)).isEqualTo(questionnaire.version());
        assertThat(PlacementQuestionnaire.versionOf(objectMapper, oldDefinition())).isNotEqualTo(questionnaire.version());
    }

    @Test
    void aSubmissionRecordsTheQuestionnaireVersion() {
        placementService.submit(USER, null, answers("llm-apps", 5, 0, 0, 0));
        assertThat(results.findById(PlacementResult.key(USER, null)).orElseThrow().questionnaireVersion()).isEqualTo(questionnaire.version());
    }

    @Test
    void anOldResultIsDisplayedWithTheLabelsOfItsOwnVersion() {
        versions.insert(new PlacementQuestionnaireVersion(OLD_VERSION, oldDefinition(), Instant.now()));
        results.save(result(OLD_VERSION, "OLD-LEVEL", "Stored title", "old-goal"));

        PlacementResponse response = placementService.resultFor(USER, null);
        assertThat(response.level().title()).isEqualTo("Old level title");
        assertThat(response.level().description()).isEqualTo("Old level description");
        assertThat(response.goal().label()).isEqualTo("Old goal label");
        assertThat(response.goal().focus()).isEqualTo("Old focus");
    }

    @Test
    void aResultWithoutKnownVersionFallsBackOnStoredValues() {
        results.save(result(null, "GONE", "Stored title", "gone-goal"));
        PlacementResponse legacy = placementService.resultFor(USER, null);
        assertThat(legacy.level().title()).isEqualTo("Stored title");
        assertThat(legacy.goal().label()).isEqualTo("gone-goal");

        results.save(result("ffffffffffffffff", "GONE", "Stored title", "gone-goal"));
        assertThat(placementService.resultFor(USER, null).level().title()).isEqualTo("Stored title");
    }

    // --- Purge des versions inutilisées ---

    private static final Instant LONG_AGO = Instant.now().minus(java.time.Duration.ofDays(400));

    @Test
    void aVersionRetiredLongAgoAndReferencedByNoResultIsPurged() {
        versions.insert(new PlacementQuestionnaireVersion(OLD_VERSION, oldDefinition(), LONG_AGO, LONG_AGO));

        assertThat(registry.purgeUnused()).isEqualTo(1);
        assertThat(versions.existsById(OLD_VERSION)).isFalse();
        assertThat(versions.existsById(questionnaire.version())).isTrue();
    }

    @Test
    void aVersionStillReferencedByAResultIsKept() {
        versions.insert(new PlacementQuestionnaireVersion(OLD_VERSION, oldDefinition(), LONG_AGO, LONG_AGO));
        results.save(result(OLD_VERSION, "OLD-LEVEL", "Stored title", "old-goal"));

        assertThat(registry.purgeUnused()).isZero();
        assertThat(versions.existsById(OLD_VERSION)).isTrue();
        assertThat(placementService.resultFor(USER, null).level().title()).isEqualTo("Old level title");
    }

    @Test
    void aVersionThatJustStoppedBeingCurrentIsMarkedRetiredAndKeptDuringTheRetention() {
        versions.insert(new PlacementQuestionnaireVersion(OLD_VERSION, oldDefinition(), LONG_AGO));

        assertThat(registry.purgeUnused()).isZero();
        PlacementQuestionnaireVersion retired = versions.findById(OLD_VERSION).orElseThrow();
        assertThat(retired.retiredAt()).isNotNull().isAfter(LONG_AGO);
        // La date de retrait n'est pas repoussée par un nouveau démarrage.
        registry.purgeUnused();
        assertThat(versions.findById(OLD_VERSION).orElseThrow().retiredAt()).isEqualTo(retired.retiredAt());
    }

    @Test
    void theCurrentVersionIsNeverPurgedAndLosesItsRetiredMark() {
        versions.deleteById(questionnaire.version());
        versions.insert(new PlacementQuestionnaireVersion(questionnaire.version(), questionnaire.definition(),
                LONG_AGO, LONG_AGO));
        versions.insert(new PlacementQuestionnaireVersion(OTHER_VERSION, oldDefinition(), LONG_AGO, LONG_AGO));

        assertThat(registry.purgeUnused()).isEqualTo(1);
        assertThat(versions.findById(questionnaire.version()).orElseThrow().retiredAt()).isNull();
        assertThat(versions.existsById(OTHER_VERSION)).isFalse();
    }
}
