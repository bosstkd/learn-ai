package com.learnai.placement;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.placement.PlacementResultVersionMigration.Candidate;
import com.learnai.placement.PlacementResultVersionMigration.LegacyResult;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.bson.Document;
import org.junit.jupiter.api.Test;

/** Règles pures de la migration 003 : retrouver la version passée par un ancien résultat, sinon la figer. */
class PlacementResultVersionMigrationTest {

    private static final PlacementDefinition CURRENT = PlacementFixtures.currentDefinition();

    private static LegacyResult result(Set<String> answered, String goal, String level, String title, LocalDate on) {
        return new LegacyResult(answered, goal, level, title, Set.of("programming", "math"), on);
    }

    private static Set<String> questionsOf(PlacementDefinition d) {
        return new HashSet<>(d.questionIds());
    }

    @Test
    void aResultMatchesTheQuestionnaireWithTheSameQuestionsGoalLevelAndDomains() {
        LegacyResult ok = result(questionsOf(CURRENT), "llm-apps", "PROGRAMMER", "Python programmer", null);
        assertThat(PlacementResultVersionMigration.matches(CURRENT, ok)).isTrue();
        assertThat(PlacementResultVersionMigration.matches(CURRENT,
                result(Set.of("goal", "programming-len"), "llm-apps", "PROGRAMMER", null, null))).isFalse();
        assertThat(PlacementResultVersionMigration.matches(CURRENT,
                result(questionsOf(CURRENT), "gone-goal", "PROGRAMMER", null, null))).isFalse();
        assertThat(PlacementResultVersionMigration.matches(CURRENT,
                result(questionsOf(CURRENT), "llm-apps", "PROGRAMMER", "Renamed title", null))).isFalse();
        assertThat(PlacementResultVersionMigration.matches(CURRENT,
                new LegacyResult(questionsOf(CURRENT), "llm-apps", "PROGRAMMER", null, Set.of("cobol"), null))).isFalse();
    }

    @Test
    void theMostRecentVersionInServiceOnTheDayOfTheResultIsChosen() {
        Candidate older = new Candidate("v1", CURRENT, LocalDate.parse("2026-11-01"));
        Candidate newer = new Candidate("v2", CURRENT, LocalDate.parse("2026-11-20"));
        Candidate current = new Candidate("v3", CURRENT, null);
        List<Candidate> all = List.of(newer, current, older);
        LegacyResult on = result(questionsOf(CURRENT), "llm-apps", "BEGINNER", null, LocalDate.parse("2026-11-25"));
        assertThat(PlacementResultVersionMigration.choose(all, on)).map(Candidate::version).contains("v2");
        LegacyResult early = result(questionsOf(CURRENT), "llm-apps", "BEGINNER", null, LocalDate.parse("2026-11-10"));
        assertThat(PlacementResultVersionMigration.choose(all, early)).map(Candidate::version).contains("v1");
        LegacyResult before = result(questionsOf(CURRENT), "llm-apps", "BEGINNER", null, LocalDate.parse("2026-10-01"));
        assertThat(PlacementResultVersionMigration.choose(all, before)).map(Candidate::version).contains("v3");
        assertThat(PlacementResultVersionMigration.choose(all,
                result(questionsOf(CURRENT), "gone", "BEGINNER", null, null))).isEmpty();
    }

    @Test
    void anUnexplainedResultIsFrozenWithItsStoredLevelTitleAndGoalId() {
        LegacyResult gone = result(Set.of(), "gone-goal", "GONE", "Stored title", null);
        PlacementDefinition frozen = PlacementResultVersionMigration.frozen(CURRENT, gone);
        assertThat(frozen.levels()).contains(new PlacementDefinition.Level("GONE", "Stored title", ""));
        assertThat(frozen.goalQuestion().options()).contains(new PlacementDefinition.GoalOption("gone-goal", "gone-goal", ""));
        assertThat(frozen.domains()).isEqualTo(CURRENT.domains());
        assertThat(PlacementResultVersionMigration.matches(frozen, gone)).isTrue();
        // Rien à compléter : identique au questionnaire courant.
        assertThat(PlacementResultVersionMigration.frozen(CURRENT,
                result(Set.of(), "llm-apps", "BEGINNER", null, null))).isEqualTo(CURRENT);
    }

    @Test
    void legacyFieldsAreReadFromTheStoredDocument() {
        Document doc = new Document("answers", new Document("goal", "llm-apps").append("programming-len", "three"))
                .append("goalId", "llm-apps").append("levelId", "BEGINNER").append("levelTitle", "Beginner")
                .append("domains", List.of(new Document("_id", "programming")))
                .append("completedAt", java.util.Date.from(java.time.Instant.parse("2026-11-30T23:30:00Z")));
        LegacyResult r = PlacementResultVersionMigration.legacyResult(doc);
        assertThat(r.answeredQuestions()).containsExactlyInAnyOrder("goal", "programming-len");
        assertThat(r.domainIds()).containsExactly("programming");
        assertThat(r.completedOn()).isEqualTo(LocalDate.parse("2026-11-30"));
    }
}
