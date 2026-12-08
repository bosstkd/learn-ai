package com.learnai.course;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.course.CourseReviews.Kind;
import com.learnai.course.CourseReviews.Review;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Dette « relecture humaine des cours non faite » : l'état de relecture est connu de l'application (registre livré),
 * montré à l'apprenant, et une diffusion publique ({@code CONTENT_REQUIRE_HUMAN_REVIEW=true}) refuse de démarrer
 * tant qu'un cours n'a pas de relecture humaine de sa version actuelle.
 */
class CourseReviewsTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static JsonNode entry(String kind, String course, String exam) throws Exception {
        return JSON.readTree("{\"courseSha256\":\"" + course + "\",\"examSha256\":\"" + exam
                + "\",\"reviewedAt\":\"2026-12-01\",\"reviewerKind\":\"" + kind + "\"}");
    }

    @Test
    void aReviewOnlyCountsForTheVersionThatWasReviewed() throws Exception {
        assertThat(CourseReviews.reviewOf(entry("human", "c", "e"), "c", "e"))
                .isEqualTo(new Review(Kind.HUMAN, LocalDate.parse("2026-12-01")));
        assertThat(CourseReviews.reviewOf(entry("ai-assisted", "c", "e"), "c", "e").kind()).isEqualTo(Kind.AI_ASSISTED);
        assertThat(CourseReviews.reviewOf(entry("human", "c", "e"), "changed", "e")).isEqualTo(Review.NONE);
        assertThat(CourseReviews.reviewOf(entry("human", "c", "e"), "c", "changed")).isEqualTo(Review.NONE);
        assertThat(CourseReviews.reviewOf(entry("robot", "c", "e"), "c", "e")).isEqualTo(Review.NONE);
        assertThat(CourseReviews.reviewOf(JSON.missingNode(), "c", "e")).isEqualTo(Review.NONE);
    }

    /** Story #98 : les flashcards rédigées d'un cours font partie de la version relue. */
    @Test
    void authoredFlashcardsArePartOfTheReviewedVersion() throws Exception {
        JsonNode withCards = JSON.readTree("{\"courseSha256\":\"c\",\"examSha256\":\"e\",\"flashcardsSha256\":\"f\","
                + "\"reviewedAt\":\"2026-12-01\",\"reviewerKind\":\"human\"}");
        assertThat(CourseReviews.reviewOf(withCards, "c", "e", "f").kind()).isEqualTo(Kind.HUMAN);
        assertThat(CourseReviews.reviewOf(withCards, "c", "e", "changed")).isEqualTo(Review.NONE);
        assertThat(CourseReviews.reviewOf(withCards, "c", "e", null)).as("cards removed since").isEqualTo(Review.NONE);
        assertThat(CourseReviews.reviewOf(entry("human", "c", "e"), "c", "e", "f")).as("cards never reviewed")
                .isEqualTo(Review.NONE);
    }

    /** Story #110 : la banque de rappel de fin de section fait partie de la version relue. */
    @Test
    void theRecallBankIsPartOfTheReviewedVersion() throws Exception {
        JsonNode withRecall = JSON.readTree("{\"courseSha256\":\"c\",\"examSha256\":\"e\",\"recallSha256\":\"r\","
                + "\"reviewedAt\":\"2026-12-01\",\"reviewerKind\":\"human\"}");
        assertThat(CourseReviews.reviewOf(withRecall, "c", "e", null, "r").kind()).isEqualTo(Kind.HUMAN);
        assertThat(CourseReviews.reviewOf(withRecall, "c", "e", null, "changed")).isEqualTo(Review.NONE);
        assertThat(CourseReviews.reviewOf(withRecall, "c", "e", null, null)).as("recall bank removed").isEqualTo(Review.NONE);
        assertThat(CourseReviews.reviewOf(entry("human", "c", "e"), "c", "e", null, "r")).as("recall never reviewed")
                .isEqualTo(Review.NONE);
    }

    @Test
    void theShippedRegisterCoversEveryCourseWithItsCurrentVersion() {
        CourseReviews reviews = new CourseReviews("classpath:course-reviews.json", "classpath*:courses/*.md", false);
        assertThat(reviews.courseIds()).hasSizeGreaterThanOrEqualTo(25);
        assertThat(reviews.summary()).doesNotContainKey(Kind.NOT_REVIEWED);
        assertThat(reviews.of("python-basics").kind()).isIn(Kind.AI_ASSISTED, Kind.HUMAN);
        assertThat(reviews.of("unknown-course")).isEqualTo(Review.NONE);
    }

    @Test
    void aPublicReleaseRefusesToStartWhileACourseAwaitsAHumanReview() {
        CourseReviews reviews = new CourseReviews("classpath:course-reviews.json", "classpath*:courses/*.md", false);
        if (reviews.summary().getOrDefault(Kind.AI_ASSISTED, 0L) == 0) {
            return; // tous relus par un expert : rien à refuser
        }
        assertThatThrownBy(() -> new CourseReviews("classpath:course-reviews.json", "classpath*:courses/*.md", true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CONTENT_REQUIRE_HUMAN_REVIEW")
                .hasMessageContaining("python-basics")
                .hasMessageContaining("--kind human");
    }

    @Test
    void aPublicReleaseStartsOnceEveryCourseHasAHumanReview(@TempDir Path dir) throws Exception {
        Path courses = Files.createDirectories(dir.resolve("courses"));
        Files.writeString(courses.resolve("solo.md"), "# Solo\r\n\r\n## One\r\n\r\nText.\r\n");
        String sha = CourseReviews.sha256(new org.springframework.core.io.FileSystemResource(courses.resolve("solo.md")));
        Path register = dir.resolve("register.json");
        // Pas d'examen sur le classpath pour « solo » : seule l'empreinte du cours compte.
        Files.writeString(register, JSON.writeValueAsString(Map.of("courses", Map.of("solo", Map.of(
                "courseSha256", sha, "examSha256", "-", "reviewedAt", "2026-12-02", "reviewerKind", "human")))));
        CourseReviews reviews = new CourseReviews("file:" + register, "file:" + courses + "/*.md", true);
        assertThat(reviews.of("solo").kind()).isEqualTo(Kind.HUMAN);

        Files.writeString(courses.resolve("solo.md"), "# Solo\n\n## One\n\nChanged after the review.\n");
        assertThatThrownBy(() -> new CourseReviews("file:" + register, "file:" + courses + "/*.md", true))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("solo");
    }

    // --- Story #101 : l'apprenant sait si le lien de révision a été confirmé par un expert ---

    @Test
    void sectionLinksAreConfirmedOnlyByAHumanForTheirCurrentContent() throws Exception {
        String sha = CourseReviews.itemSha256("link", "Which collection keeps order?", "2", "Lists");
        JsonNode entry = JSON.readTree("{\"humanConfirmations\":{\"sectionLinks\":[\"q1\",\"gone\"]},"
                + "\"itemConfirmations\":{\"sectionLinks\":{"
                + "\"q2\":{\"sha256\":\"" + sha + "\",\"reviewer\":\"Dr Ada Lovelace\",\"confirmedAt\":\"2026-12-04\"},"
                + "\"q3\":{\"sha256\":\"" + sha + "\",\"reviewer\":\"\"}}}}");
        Map<String, String> fileLinks = Map.of("q1", "sha-of-q1-in-the-file");
        Review human = new Review(Kind.HUMAN, LocalDate.of(2026, 12, 4));
        assertThat(CourseReviews.confirmedLinks(entry, human, fileLinks))
                .as("full human review (file content) + item confirmation by a named reviewer")
                .containsExactlyInAnyOrderEntriesOf(Map.of("q1", "sha-of-q1-in-the-file", "q2", sha));
        assertThat(CourseReviews.confirmedLinks(entry, new Review(Kind.AI_ASSISTED, LocalDate.of(2026, 12, 4)),
                fileLinks)).as("an AI-assisted review confirms nothing").containsOnlyKeys("q2");
        assertThat(CourseReviews.confirmedLinks(JSON.missingNode(), human, fileLinks)).isEmpty();
    }

    @Test
    void theShippedRegisterAnswersForTheCurrentContentOnly() {
        CourseReviews reviews = new CourseReviews("classpath:course-reviews.json", "classpath*:courses/*.md", false);
        assertThat(reviews.sectionLinkConfirmed("python-basics", "no-such-question", "Prompt?", 1, "Title"))
                .isFalse();
        assertThat(reviews.confirmedLinkCount()).isNotNegative();
    }

    /** Story #103 : les affirmations vrai/faux sont lues comme les liens (écran de relecture experte). */
    @Test
    void trueFalseStatementsAreConfirmedLikeLinks() throws Exception {
        String sha = CourseReviews.itemSha256("tf", "Lists keep order.", "true", "They do.");
        JsonNode entry = JSON.readTree("{\"itemConfirmations\":{\"trueFalseStatements\":{"
                + "\"tf1\":{\"sha256\":\"" + sha + "\",\"reviewer\":\"Dr Ada Lovelace\"}}}}");
        Review ai = new Review(Kind.AI_ASSISTED, LocalDate.of(2026, 12, 4));
        assertThat(CourseReviews.confirmedItems(entry, ai, Map.of(), "trueFalseStatements"))
                .containsExactlyEntriesOf(Map.of("tf1", sha));
        assertThat(CourseReviews.confirmedItems(entry, ai, Map.of(), "sectionLinks")).isEmpty();
        CourseReviews reviews = new CourseReviews("classpath:course-reviews.json", "classpath*:courses/*.md", false);
        assertThat(reviews.trueFalseConfirmed("python-basics", "no-such-question", "S.", "true", "E.")).isFalse();
    }

    /**
     * Story #111 : une question de RAPPEL est confirmée une par une (fiche {@code sheet --items} ou écran Admin
     * reporté par {@code confirm}) pour SON contenu actuel ; une relecture humaine complète la confirme aussi.
     */
    @Test
    void recallQuestionsAreConfirmedOneByOneForTheirCurrentContent(@TempDir Path dir) throws Exception {
        JsonNode first = JSON.readTree(new org.springframework.core.io.ClassPathResource("recall/python-basics.json")
                .getInputStream()).path("questions").get(0);
        String type = first.hasNonNull("type") ? first.path("type").asText() : "CHOICE";
        java.util.List<String> options = new java.util.ArrayList<>();
        if (!"TRUE_FALSE".equals(type)) {
            first.path("options").forEach(o -> options.add(o.path("id").asText() + ") " + o.path("label").asText()));
        }
        String sha = CourseReviews.recallSha256(first.path("section").asInt(), type, first.path("prompt").asText(),
                options, first.path("correctOptionId").asText(), first.path("explanation").asText());
        com.fasterxml.jackson.databind.node.ObjectNode register = (com.fasterxml.jackson.databind.node.ObjectNode)
                JSON.readTree(new org.springframework.core.io.ClassPathResource("course-reviews.json").getInputStream());
        com.fasterxml.jackson.databind.node.ObjectNode entry =
                (com.fasterxml.jackson.databind.node.ObjectNode) register.path("courses").path("python-basics");
        entry.putObject("itemConfirmations").putObject(CourseReviews.RECALL_GROUP).putObject(first.path("id").asText())
                .put("sha256", sha).put("reviewer", "Dr Ada Lovelace").put("confirmedAt", "2026-12-06");
        Path file = dir.resolve("register.json");
        Files.writeString(file, JSON.writeValueAsString(register));
        CourseReviews reviews = new CourseReviews("file:" + file, "classpath*:courses/*.md", false);
        assertThat(reviews.recallQuestionConfirmed("python-basics", first.path("id").asText(), sha)).isTrue();
        assertThat(reviews.recallQuestionConfirmed("python-basics", first.path("id").asText(), "0".repeat(64)))
                .as("content changed since the confirmation").isFalse();

        JsonNode human = JSON.readTree("{\"humanConfirmations\":{\"recallQuestions\":[\"r1\"]}}");
        assertThat(CourseReviews.confirmedItems(human, new Review(Kind.HUMAN, LocalDate.of(2026, 12, 6)),
                Map.of("r1", "sha-r1"), CourseReviews.RECALL_GROUP)).containsExactlyEntriesOf(Map.of("r1", "sha-r1"));
    }
}
