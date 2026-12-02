package com.learnai.course;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Registre de relecture éditoriale des cours ({@code src/test/resources/course-reviews.json}, procédure dans
 * docs/05-redaction-des-cours.md) : chaque cours et son examen ont été relus dans leur version actuelle.
 * L'empreinte SHA-256 enregistrée doit correspondre au fichier : toute modification d'un cours ou d'un examen
 * exige une nouvelle relecture, tracée en mettant à jour son entrée (empreintes, date, relecteur, notes).
 */
class CourseReviewRegisterTest {

    private static final Path COURSES = Path.of("src/main/resources/courses");
    private static final Path EXAMS = Path.of("src/main/resources/exams");
    private static final Path REGISTER = Path.of("src/test/resources/course-reviews.json");
    /** Points de la relecture (docs/05-redaction-des-cours.md, « Relecture éditoriale »). */
    static final Set<String> CHECKLIST = Set.of("english", "technical-accuracy", "fit-with-summary", "anchoring",
            "exam", "originality");

    private static JsonNode reviews;
    private static Set<String> courseIds;

    @BeforeAll
    static void read() throws IOException {
        reviews = new ObjectMapper().readTree(REGISTER.toFile()).get("courses");
        try (Stream<Path> files = Files.list(COURSES)) {
            courseIds = new TreeSet<>(files.map(p -> p.getFileName().toString()).filter(n -> n.endsWith(".md"))
                    .map(n -> n.substring(0, n.length() - ".md".length())).toList());
        }
    }

    /** SHA-256 (hexadécimal) du texte, fins de ligne normalisées (indépendant de la plateforme). */
    static String sha256(Path file) throws IOException {
        String text = Files.readString(file, StandardCharsets.UTF_8).replace("\r\n", "\n");
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void everyCourseHasAReviewOfItsCurrentVersion() throws IOException {
        assertThat(courseIds).hasSizeGreaterThanOrEqualTo(25);
        List<String> stale = new ArrayList<>();
        for (String id : courseIds) {
            JsonNode review = reviews.get(id);
            String course = sha256(COURSES.resolve(id + ".md"));
            String exam = sha256(EXAMS.resolve(id + ".json"));
            if (review == null) {
                stale.add(id + ": not reviewed (course " + course + ", exam " + exam + ")");
                continue;
            }
            if (!course.equals(review.path("courseSha256").asText())) {
                stale.add(id + ": course changed since its review, new courseSha256 = " + course);
            }
            if (!exam.equals(review.path("examSha256").asText())) {
                stale.add(id + ": exam changed since its review, new examSha256 = " + exam);
            }
        }
        assertThat(stale).as("review again, then update src/test/resources/course-reviews.json").isEmpty();
    }

    @Test
    void reviewsAreCompleteAndOnlyConcernExistingCourses() {
        reviews.fieldNames().forEachRemaining(id -> {
            assertThat(courseIds).as("review of an unknown course").contains(id);
            JsonNode review = reviews.get(id);
            assertThat(review.path("reviewer").asText()).as(id + " reviewer").isNotBlank();
            assertThat(LocalDate.parse(review.path("reviewedAt").asText())).as(id + " date")
                    .isBeforeOrEqualTo(LocalDate.now().plusDays(1));
            List<String> checked = new ArrayList<>();
            review.path("checked").forEach(c -> checked.add(c.asText()));
            assertThat(checked).as(id + " checklist").containsExactlyInAnyOrderElementsOf(CHECKLIST);
            assertThat(review.path("notes").asText()).as(id + " notes").isNotBlank();
        });
    }

    /** Relecture question par question : chaque question de l'examen actuel figure dans {@code examQuestionsReviewed}. */
    @Test
    void everyExamQuestionWasReviewedIndividually() throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        for (String id : courseIds) {
            List<String> questions = new ArrayList<>();
            mapper.readTree(EXAMS.resolve(id + ".json").toFile()).path("questions")
                    .forEach(q -> questions.add(q.path("id").asText()));
            List<String> reviewed = new ArrayList<>();
            reviews.path(id).path("examQuestionsReviewed").forEach(q -> reviewed.add(q.asText()));
            assertThat(reviewed).as(id + " examQuestionsReviewed").containsExactlyInAnyOrderElementsOf(questions);
        }
    }
}
