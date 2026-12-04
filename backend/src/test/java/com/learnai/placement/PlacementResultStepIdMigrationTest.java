package com.learnai.placement;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.bson.Document;
import org.junit.jupiter.api.Test;

class PlacementResultStepIdMigrationTest {

    private static final Map<String, String> STEPS = Map.of("math", "mathematics", "programming", "python");

    @Test
    void missingOrBlankStepIdIsCompletedWithoutTouchingTheOriginal() {
        Document missing = new Document("_id", "math").append("scorePercent", 66).append("mastery", "NONE");
        Document blank = new Document("_id", "programming").append("stepId", "").append("scorePercent", 0);
        List<Document> upgraded = PlacementResultStepIdMigration.withStepIds(List.of(missing, blank), STEPS);
        assertThat(upgraded).extracting(d -> d.get("stepId")).containsExactly("mathematics", "python");
        assertThat(upgraded.get(0)).containsEntry("scorePercent", 66);
        assertThat(missing).doesNotContainKey("stepId");
    }

    @Test
    void nothingToCompleteReturnsNull() {
        Document done = new Document("_id", "math").append("stepId", "mathematics");
        Document unknown = new Document("_id", "unknown");
        assertThat(PlacementResultStepIdMigration.withStepIds(List.of(done, unknown), STEPS)).isNull();
    }

    @Test
    void preThresholdFormatIsDetected() {
        assertThat(PlacementResultStepIdMigration.isPreThresholdFormat(new Document("mastery", "PARTIAL")
                .append("scorePercent", 1))).isTrue();
        assertThat(PlacementResultStepIdMigration.isPreThresholdFormat(new Document("mastery", "NONE"))).isTrue();
        assertThat(PlacementResultStepIdMigration.isPreThresholdFormat(new Document("mastery", "NONE")
                .append("scorePercent", 0).append("selfLevel", 1))).isTrue();
        assertThat(PlacementResultStepIdMigration.isPreThresholdFormat(new Document("mastery", "NONE")
                .append("scorePercent", 0))).isFalse();
    }

    @Test
    void partialBecomesNoneWithItsComputedScore() {
        Document legacy = new Document("_id", "math").append("selfLevel", 2).append("correctAnswers", 2)
                .append("knowledgeQuestions", 3).append("mastery", "PARTIAL");

        Document upgraded = PlacementResultStepIdMigration.upgradePreThreshold(legacy);

        assertThat(upgraded.get("mastery")).isEqualTo("NONE");
        assertThat(upgraded.get("scorePercent")).isEqualTo(66);
        assertThat(upgraded).doesNotContainKey("selfLevel").containsEntry("_id", "math");
        assertThat(PlacementResultStepIdMigration.isPreThresholdFormat(upgraded)).isFalse();
        assertThat(legacy).containsEntry("mastery", "PARTIAL").containsKey("selfLevel");
    }

    @Test
    void missingScoreIsComputedAndMasteryKept() {
        Document upgraded = PlacementResultStepIdMigration.upgradePreThreshold(new Document("_id", "programming")
                .append("correctAnswers", 3).append("knowledgeQuestions", 3).append("mastery", "MASTERED"));
        assertThat(upgraded.get("mastery")).isEqualTo("MASTERED");
        assertThat(upgraded.get("scorePercent")).isEqualTo(100);
        assertThat(PlacementResultStepIdMigration.upgradePreThreshold(new Document("mastery", "NONE"))
                .get("scorePercent")).isEqualTo(0);
    }
}
