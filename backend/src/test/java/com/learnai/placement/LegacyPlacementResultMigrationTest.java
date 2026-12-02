package com.learnai.placement;

import static org.assertj.core.api.Assertions.assertThat;

import org.bson.Document;
import org.junit.jupiter.api.Test;

class LegacyPlacementResultMigrationTest {

    @Test
    void partialBecomesNoneWithItsComputedScore() {
        Document legacy = new Document("_id", "math").append("selfLevel", 2).append("correctAnswers", 2)
                .append("knowledgeQuestions", 3).append("mastery", "PARTIAL");
        assertThat(LegacyPlacementResultMigration.isLegacy(legacy)).isTrue();

        Document upgraded = LegacyPlacementResultMigration.upgrade(legacy);

        assertThat(upgraded.get("mastery")).isEqualTo("NONE");
        assertThat(upgraded.get("scorePercent")).isEqualTo(66);
        assertThat(upgraded).doesNotContainKey("selfLevel").containsEntry("_id", "math");
        assertThat(LegacyPlacementResultMigration.isLegacy(upgraded)).isFalse();
        assertThat(legacy).containsEntry("mastery", "PARTIAL").containsKey("selfLevel");
    }

    @Test
    void missingScoreIsComputedAndMasteryKept() {
        Document legacy = new Document("_id", "programming").append("correctAnswers", 3)
                .append("knowledgeQuestions", 3).append("mastery", "MASTERED");
        Document upgraded = LegacyPlacementResultMigration.upgrade(legacy);
        assertThat(upgraded.get("mastery")).isEqualTo("MASTERED");
        assertThat(upgraded.get("scorePercent")).isEqualTo(100);
    }

    @Test
    void domainWithoutQuestionsScoresZero() {
        Document upgraded = LegacyPlacementResultMigration.upgrade(new Document("mastery", "NONE"));
        assertThat(upgraded.get("scorePercent")).isEqualTo(0);
    }

    @Test
    void currentDomainIsNotLegacy() {
        Document current = new Document("_id", "ml").append("correctAnswers", 1).append("knowledgeQuestions", 3)
                .append("scorePercent", 33).append("mastery", "NONE");
        assertThat(LegacyPlacementResultMigration.isLegacy(current)).isFalse();
    }
}
