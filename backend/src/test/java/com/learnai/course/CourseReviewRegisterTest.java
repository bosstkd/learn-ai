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
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Registre de relecture éditoriale des cours ({@code src/main/resources/course-reviews.json}, procédure dans
 * docs/05-redaction-des-cours.md) : chaque cours et son examen ont été relus dans leur version actuelle.
 * L'empreinte SHA-256 enregistrée doit correspondre au fichier : toute modification d'un cours ou d'un examen
 * exige une nouvelle relecture, tracée en mettant à jour son entrée (empreintes, date, relecteur, notes) avec
 * {@code scripts/course-review.py record}. {@code reviewerKind} distingue la relecture assistée par IA
 * ({@code ai-assisted}) de celle d'un expert humain ({@code human}) : une diffusion publique exige une relecture
 * humaine de chaque cours ({@link #publicReleaseRequiresAHumanReviewOfEveryCourse}, activé par
 * {@code -Dlearnai.release=true} ou {@code LEARNAI_RELEASE=1}), qui confirme une à une affirmations vrai/faux,
 * liens question -> section, points clés et flashcards rédigées (story #98 : les flashcards rédigées
 * {@code flashcards/<courseId>.json} font partie de la version relue).
 */
class CourseReviewRegisterTest {

    private static final Path COURSES = Path.of("src/main/resources/courses");
    private static final Path EXAMS = Path.of("src/main/resources/exams");
    /** Flashcards rédigées (facultatives) : relues avec le cours (story #98). */
    private static final Path FLASHCARDS = Path.of("src/main/resources/flashcards");
    /** Banque de rappel de fin de section (story #110) : relue avec le cours. */
    private static final Path RECALL = Path.of("src/main/resources/recall");
    private static final Path REGISTER = Path.of("src/main/resources/course-reviews.json");
    /** Points de la relecture (docs/05-redaction-des-cours.md, « Relecture éditoriale »). */
    static final Set<String> CHECKLIST = Set.of("english", "technical-accuracy", "fit-with-summary", "anchoring",
            "exam", "originality");

    /** Types de relecture : assistée par IA (à confirmer) ou faite par un expert humain nommé. */
    static final Set<String> REVIEWER_KINDS = Set.of("ai-assisted", "human");
    /** Mention d'une IA dans le nom du relecteur (refusée pour une relecture humaine). */
    private static final java.util.regex.Pattern AI_MENTION = java.util.regex.Pattern.compile(
            "(?i)\\b(IA|AI|assist[ée]e?|assisted|LLM|GPT|Claude)\\b");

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
            Path cardsFile = FLASHCARDS.resolve(id + ".json");
            String cards = Files.exists(cardsFile) ? sha256(cardsFile) : null;
            String recorded = review.hasNonNull("flashcardsSha256") ? review.get("flashcardsSha256").asText() : null;
            if (!java.util.Objects.equals(cards, recorded)) {
                stale.add(id + ": authored flashcards changed since the review, new flashcardsSha256 = " + cards);
            }
            // Story #110 : la banque de rappel de fin de section fait partie de la version relue.
            Path recallFile = RECALL.resolve(id + ".json");
            String recall = Files.exists(recallFile) ? sha256(recallFile) : null;
            String recordedRecall = review.hasNonNull("recallSha256") ? review.get("recallSha256").asText() : null;
            if (!java.util.Objects.equals(recall, recordedRecall)) {
                stale.add(id + ": recall questions changed since the review, new recallSha256 = " + recall);
            }
            if (recall != null) {
                List<String> reviewed = new ArrayList<>();
                review.path("recallQuestionsReviewed").forEach(q -> reviewed.add(q.asText()));
                List<String> current = new ArrayList<>();
                new ObjectMapper().readTree(recallFile.toFile()).path("questions")
                        .forEach(q -> current.add(q.path("id").asText()));
                if (!new java.util.HashSet<>(reviewed).equals(new java.util.HashSet<>(current))) {
                    stale.add(id + ": recallQuestionsReviewed must list every recall question");
                }
            }
        }
        assertThat(stale).as("review again, then update src/main/resources/course-reviews.json").isEmpty();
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
            String kind = review.path("reviewerKind").asText();
            assertThat(REVIEWER_KINDS).as(id + " reviewerKind").contains(kind);
            if (kind.equals("human")) {
                assertThat(review.path("reviewer").asText()).as(id + ": a human review names the human reviewer")
                        .doesNotContainPattern(AI_MENTION);
            }
        });
    }

    static boolean releaseCheck() {
        return Boolean.getBoolean("learnai.release") || "1".equals(System.getenv("LEARNAI_RELEASE"));
    }

    /**
     * Cours dont la version actuelle n'a pas encore été relue par un expert humain, ou dont la relecture humaine
     * ne confirme pas une à une ses affirmations vrai/faux et ses liens question -> section (story #95).
     */
    static List<String> awaitingHumanReview() throws IOException {
        List<String> pending = new ArrayList<>();
        for (String id : courseIds) {
            if (!"human".equals(reviews.path(id).path("reviewerKind").asText()) || !confirmsEverything(id)) {
                pending.add(id);
            }
        }
        return pending;
    }

    /** Identifiants des flashcards rédigées du cours (vide sans fichier). */
    static List<String> authoredCardIds(String courseId) throws IOException {
        Path file = FLASHCARDS.resolve(courseId + ".json");
        List<String> ids = new ArrayList<>();
        if (Files.exists(file)) {
            new ObjectMapper().readTree(file.toFile()).path("cards").forEach(c -> ids.add(c.path("id").asText()));
        }
        return ids;
    }

    /** Identifiants des points clés du cours, {@code s<section>.<n>} (même calcul que course-review.py). */
    static List<String> keyTakeawayIds(String courseId) throws IOException {
        List<String> ids = new ArrayList<>();
        for (CourseSection section : CourseMarkdown.split(courseId,
                Files.readString(COURSES.resolve(courseId + ".md"), StandardCharsets.UTF_8))) {
            for (int i = 1; i <= section.keyTakeaways().size(); i++) {
                ids.add("s" + section.order() + "." + i);
            }
        }
        return ids;
    }

    /**
     * Éléments à confirmer un par un par l'expert : {@code trueFalseStatements}, {@code sectionLinks},
     * {@code keyTakeaways} et {@code authoredFlashcards} (story #98) (identifiants).
     */
    static Map<String, List<String>> toConfirm(String courseId) throws IOException {
        List<String> trueFalse = new ArrayList<>();
        List<String> links = new ArrayList<>();
        new ObjectMapper().readTree(EXAMS.resolve(courseId + ".json").toFile()).path("questions").forEach(q -> {
            if ("TRUE_FALSE".equals(q.path("type").asText())) {
                trueFalse.add(q.path("id").asText());
            }
            if (q.hasNonNull("section")) {
                links.add(q.path("id").asText());
            }
        });
        List<String> recall = new ArrayList<>(recallFingerprints(courseId).keySet());
        return Map.of("trueFalseStatements", trueFalse, "sectionLinks", links,
                "keyTakeaways", keyTakeawayIds(courseId), "authoredFlashcards", authoredCardIds(courseId),
                "recallQuestions", recall);
    }

    static boolean confirmsEverything(String courseId) throws IOException {
        JsonNode given = reviews.path(courseId).path("humanConfirmations");
        Map<String, Map<String, String>> items = itemFingerprints(courseId);
        for (Map.Entry<String, List<String>> expected : toConfirm(courseId).entrySet()) {
            List<String> ids = new ArrayList<>();
            given.path(expected.getKey()).forEach(n -> ids.add(n.asText()));
            if (new TreeSet<>(ids).equals(new TreeSet<>(expected.getValue())) && ids.size() == expected.getValue().size()) {
                continue;
            }
            // Story #99/#105 : éléments confirmables un par un (« itemConfirmations », empreinte à jour).
            Map<String, String> current = items.get(expected.getKey());
            if (current == null) {
                return false;
            }
            JsonNode byItem = reviews.path(courseId).path("itemConfirmations").path(expected.getKey());
            for (String id : expected.getValue()) {
                if (!ids.contains(id) && !byItem.path(id).path("sha256").asText().equals(current.get(id))) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Empreinte d'un élément confirmable un par un (story #99, même calcul que {@code course-review.py
     * item_sha256}) : vrai/faux = énoncé, réponse, explication ; lien = énoncé, numéro et titre de la section.
     */
    static String itemSha256(String kind, String prompt, String answerOrSection, String explanationOrTitle) {
        return CourseReviews.itemSha256(kind, prompt, answerOrSection, explanationOrTitle);
    }

    /** Empreinte d'un point clé (story #105, même calcul que {@code course-review.py takeaway_sha256}). */
    static String keyTakeawaySha256(String sectionTitle, String point) {
        return PracticeDifficultyReportTest.sha256("key-takeaway\n" + sectionTitle + "\n" + point);
    }

    /** Empreinte d'une flashcard rédigée (story #105, même calcul que {@code course-review.py card_sha256}). */
    static String authoredCardSha256(String front, String back, String explanation) {
        return PracticeDifficultyReportTest.sha256("authored-flashcard\n" + front + "\n" + back + "\n"
                + (explanation == null ? "" : explanation));
    }

    /**
     * Empreintes actuelles des éléments confirmables un par un d'un cours, par clé de confirmation puis par
     * identifiant : vrai/faux et liens (story #99), points clés et flashcards rédigées (story #105).
     */
    static Map<String, Map<String, String>> itemFingerprints(String courseId) throws IOException {
        List<CourseSection> sections = CourseMarkdown.split(courseId,
                Files.readString(COURSES.resolve(courseId + ".md"), StandardCharsets.UTF_8));
        List<String> titles = sections.stream().map(CourseSection::title).toList();
        Map<String, String> takeaways = new java.util.HashMap<>();
        for (CourseSection section : sections) {
            for (int i = 0; i < section.keyTakeaways().size(); i++) {
                takeaways.put("s" + section.order() + "." + (i + 1),
                        keyTakeawaySha256(section.title(), section.keyTakeaways().get(i)));
            }
        }
        Map<String, String> cards = new java.util.HashMap<>();
        Path cardFile = FLASHCARDS.resolve(courseId + ".json");
        if (Files.exists(cardFile)) {
            new ObjectMapper().readTree(cardFile.toFile()).path("cards").forEach(c -> cards.put(c.path("id").asText(),
                    authoredCardSha256(c.path("front").asText(), c.path("back").asText(),
                            c.hasNonNull("explanation") ? c.path("explanation").asText() : null)));
        }
        Map<String, String> trueFalse = new java.util.HashMap<>();
        Map<String, String> links = new java.util.HashMap<>();
        new ObjectMapper().readTree(EXAMS.resolve(courseId + ".json").toFile()).path("questions").forEach(q -> {
            String id = q.path("id").asText();
            if ("TRUE_FALSE".equals(q.path("type").asText())) {
                trueFalse.put(id, itemSha256("tf", q.path("prompt").asText(), q.path("correctOptionId").asText(),
                        q.path("explanation").asText()));
            }
            if (q.hasNonNull("section")) {
                int order = q.path("section").asInt();
                links.put(id, itemSha256("link", q.path("prompt").asText(), String.valueOf(order),
                        order >= 1 && order <= titles.size() ? titles.get(order - 1) : ""));
            }
        });
        return Map.of("trueFalseStatements", trueFalse, "sectionLinks", links, "keyTakeaways", takeaways,
                "authoredFlashcards", cards, "recallQuestions", recallFingerprints(courseId));
    }

    /**
     * Story #111 : empreintes des questions de RAPPEL livrées ({@code CourseReviews.recallSha256}, même calcul que
     * {@code course-review.py recall_sha256}), dans l'ordre du fichier ; vide sans fichier.
     */
    static Map<String, String> recallFingerprints(String courseId) throws IOException {
        Map<String, String> recall = new java.util.LinkedHashMap<>();
        Path file = RECALL.resolve(courseId + ".json");
        if (Files.exists(file)) {
            new ObjectMapper().readTree(file.toFile()).path("questions").forEach(q -> {
                String type = q.hasNonNull("type") ? q.path("type").asText() : "CHOICE";
                List<String> options = new ArrayList<>();
                if (!"TRUE_FALSE".equals(type)) {
                    q.path("options").forEach(o -> options.add(o.path("id").asText() + ") " + o.path("label").asText()));
                }
                recall.put(q.path("id").asText(), CourseReviews.recallSha256(q.path("section").asInt(), type,
                        q.path("prompt").asText(), options, q.path("correctOptionId").asText(),
                        q.path("explanation").asText()));
            });
        }
        return recall;
    }

    /**
     * Story #101 : une correction faite EN BASE reportée dans le fichier relu ({@code course-review.py adopt}) est
     * tracée dans l'entrée du cours ({@code databaseEdits}) : question de l'examen (ou retirée depuis), date,
     * champs modifiés.
     */
    @Test
    void databaseEditsReportedInTheFilesAreTraced() throws IOException {
        for (String id : courseIds) {
            JsonNode edits = reviews.path(id).path("databaseEdits");
            if (edits.isMissingNode()) {
                continue;
            }
            Set<String> known = new TreeSet<>();
            new ObjectMapper().readTree(EXAMS.resolve(id + ".json").toFile()).path("questions")
                    .forEach(q -> known.add(q.path("id").asText()));
            reviews.path(id).path("retiredQuestionIds").forEach(q -> known.add(q.asText()));
            assertThat(edits.isArray()).as(id + " databaseEdits").isTrue();
            edits.forEach(edit -> {
                assertThat(known).as(id + ": database edit of an unknown question").contains(edit.path("questionId").asText());
                assertThat(LocalDate.parse(edit.path("adoptedAt").asText())).as(id + " adoptedAt")
                        .isBeforeOrEqualTo(LocalDate.now().plusDays(1));
                assertThat(edit.path("changedFields").isArray()).as(id + " changedFields").isTrue();
            });
        }
    }

    /**
     * Story #121 : une banque de RAPPEL modifiée en ligne reportée dans son fichier ({@code course-review.py
     * adopt-recall}) est tracée ({@code recallDatabaseEdits}) : empreinte en ligne, questions reportées (toutes dans
     * le fichier relu), date.
     */
    @Test
    void recallDatabaseEditsReportedInTheFilesAreTraced() {
        for (String id : courseIds) {
            JsonNode edits = reviews.path(id).path("recallDatabaseEdits");
            if (edits.isMissingNode()) {
                continue;
            }
            assertThat(edits.isArray()).as(id + " recallDatabaseEdits").isTrue();
            edits.forEach(edit -> {
                assertThat(edit.path("fingerprint").asText()).as(id + " fingerprint").matches("[0-9a-f]{64}");
                assertThat(edit.path("questions").isArray()).as(id + " questions").isTrue();
                assertThat(LocalDate.parse(edit.path("adoptedAt").asText())).as(id + " adoptedAt")
                        .isBeforeOrEqualTo(LocalDate.now().plusDays(1));
            });
        }
    }

    /** Story #99 : empreintes identiques à celles du script (valeurs calculées par course-review.py). */
    @Test
    void itemFingerprintsMatchTheReviewScript() {
        assertThat(itemSha256("tf", "Lists are mutable.", "true", "You can change them."))
                .isEqualTo("587ce5dd9d7f6c6eb3e7b1c7b6ddd48f717552964cdc529bd5a45596db077b2c");
        assertThat(itemSha256("link", "Which collection keeps order?", "2", "Lists"))
                .isEqualTo("edbfe779497afceeee0053148e5975383279914e3b29ebe908ff2696f5850850");
        // Story #105 : points clés et flashcards rédigées, confirmables un par un eux aussi.
        assertThat(keyTakeawaySha256("Lists", "Lists keep their order."))
                .isEqualTo("44b0c7b7b29201163722400a41c11c7645077317b3d7f3868f4a7caa25020fa5");
        assertThat(authoredCardSha256("What is a list?", "An ordered sequence", "Mutable."))
                .isEqualTo("83c4380a77efd3720203984f94ca8269a2d3c5a3e3a7a9dd74be154fdbb7e91d");
        assertThat(authoredCardSha256("What is a list?", "An ordered sequence", null))
                .isEqualTo("5c8c957077557285291b02532305424f3e0f3666c3335f8b1babf6454b3fc981");
        // Story #111 : questions de rappel, confirmables une par une elles aussi.
        assertThat(CourseReviews.recallSha256(2, "CHOICE", "Which keeps order?", List.of("a) A list", "b) A set"),
                "a", "Lists keep order."))
                .isEqualTo("356a0607c70c419a5b1b35c3923049d7044a7749649e7e2fdaf6ebe1897868ce");
        assertThat(CourseReviews.recallSha256(1, "TRUE_FALSE", "Sets keep order.", List.of(), "false", "They do not."))
                .isEqualTo("1c6df99e3ff33070ed0541d39f465723a5598d4a78d4303eee8077a9b06fb10b");
    }

    /**
     * Story #99 : une confirmation élément par élément est HUMAINE (relecteur nommé, sans mention d'IA), datée, et
     * vise une affirmation vrai/faux ou un lien existant ; une empreinte périmée ne confirme plus rien.
     */
    @Test
    void itemConfirmationsAreMadeByANamedHumanOnExistingItems() throws IOException {
        for (String id : courseIds) {
            JsonNode byKind = reviews.path(id).path("itemConfirmations");
            Map<String, Map<String, String>> items = itemFingerprints(id);
            byKind.fieldNames().forEachRemaining(kind -> {
                assertThat(items).as(id + ": unknown confirmation kind").containsKey(kind);
                byKind.path(kind).fields().forEachRemaining(e -> {
                    assertThat(items.get(kind)).as(id + "/" + e.getKey()).containsKey(e.getKey());
                    String reviewer = e.getValue().path("reviewer").asText();
                    assertThat(reviewer).as(id + "/" + e.getKey() + " reviewer").isNotBlank();
                    assertThat(AI_MENTION.matcher(reviewer).find()).as(id + ": AI mention in " + reviewer).isFalse();
                    assertThat(LocalDate.parse(e.getValue().path("confirmedAt").asText())).isNotNull();
                    assertThat(e.getValue().path("sha256").asText()).matches("[0-9a-f]{64}");
                });
            });
        }
    }

    /**
     * Story #95 : les confirmations ne figurent que dans une relecture HUMAINE (inscrite avec la fiche cochée,
     * {@code record --kind human --sheet}) ; une relecture assistée par IA n'en porte jamais.
     */
    @Test
    void onlyAHumanReviewConfirmsTheTrueFalseStatementsAndTheSectionLinks() throws IOException {
        for (String id : courseIds) {
            JsonNode review = reviews.path(id);
            if (!"human".equals(review.path("reviewerKind").asText())) {
                assertThat(review.has("humanConfirmations")).as(id + ": confirmations without a human review").isFalse();
            }
        }
        // 75 affirmations vrai/faux (3 par cours) et 375 liens à confirmer dans les cours livrés (15 par cours, story #57 ; story
        // #110 : les 2 questions ajoutées par la story #56 pour le rappel sont retirées, le rappel a sa propre banque)
        int trueFalse = 0;
        int links = 0;
        for (String id : courseIds) {
            trueFalse += toConfirm(id).get("trueFalseStatements").size();
            links += toConfirm(id).get("sectionLinks").size();
        }
        assertThat(trueFalse).isEqualTo(3 * courseIds.size());
        assertThat(links).isEqualTo(15 * courseIds.size());
        // Story #98 : chaque point clé (3 à 5 par section) et chaque flashcard rédigée est aussi à confirmer.
        int takeaways = 0;
        int cards = 0;
        for (String id : courseIds) {
            takeaways += toConfirm(id).get("keyTakeaways").size();
            cards += toConfirm(id).get("authoredFlashcards").size();
        }
        assertThat(takeaways).isGreaterThanOrEqualTo(3 * 3 * courseIds.size());
        assertThat(cards).isPositive();
    }

    /** Story #98 : chaque flashcard rédigée a été relue une à une, avec le cours ; aucun fichier sans cours. */
    @Test
    void everyAuthoredFlashcardWasReviewedIndividually() throws IOException {
        for (String id : courseIds) {
            List<String> reviewed = new ArrayList<>();
            reviews.path(id).path("flashcardsReviewed").forEach(c -> reviewed.add(c.asText()));
            assertThat(reviewed).as(id + " flashcardsReviewed").containsExactlyInAnyOrderElementsOf(authoredCardIds(id));
        }
        try (Stream<Path> files = Files.list(FLASHCARDS)) {
            files.map(p -> p.getFileName().toString().replaceFirst("\\.json$", ""))
                    .forEach(id -> assertThat(courseIds).as("flashcards of an unknown course").contains(id));
        }
    }

    /**
     * Diffusion publique (-Dlearnai.release=true ou LEARNAI_RELEASE=1, voir devpilot-verify.sh) : chaque cours
     * doit avoir été relu par un expert humain dans sa version actuelle (les empreintes sont vérifiées par
     * {@link #everyCourseHasAReviewOfItsCurrentVersion}). Sans ce réglage, le test est ignoré.
     */
    @Test
    void publicReleaseRequiresAHumanReviewOfEveryCourse() throws IOException {
        Assumptions.assumeTrue(releaseCheck(), "not a public release build ("
                + awaitingHumanReview().size() + " course(s) awaiting a human review)");
        assertThat(awaitingHumanReview())
                .as("record a human review with scripts/course-review.py record <courseId> --kind human --sheet ...")
                .isEmpty();
    }

    @Test
    void aHumanReviewerIsNamedWithoutMentioningAnAi() {
        assertThat("James (relecture assistée par IA)").containsPattern(AI_MENTION);
        assertThat("Dr Ada Lovelace").doesNotContainPattern(AI_MENTION);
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

    /**
     * Story #100 : une question retirée de l'examen ({@code retiredQuestionIds}, inscrite par
     * {@code course-review.py record --retire}) n'est ni une question actuelle ni l'ancien identifiant d'une question
     * renommée ({@code formerIds}) : un renommage se déclare dans {@code formerIds}, jamais comme un retrait.
     */
    @Test
    void retiredQuestionsAreNeitherCurrentNorRenamedQuestions() throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        for (String id : courseIds) {
            List<String> current = new ArrayList<>();
            mapper.readTree(EXAMS.resolve(id + ".json").toFile()).path("questions").forEach(q -> {
                current.add(q.path("id").asText());
                q.path("formerIds").forEach(f -> current.add(f.asText()));
            });
            List<String> retired = new ArrayList<>();
            reviews.path(id).path("retiredQuestionIds").forEach(q -> retired.add(q.asText()));
            assertThat(retired).as(id + " retiredQuestionIds").doesNotHaveDuplicates()
                    .doesNotContainAnyElementsOf(current);
        }
    }
}
