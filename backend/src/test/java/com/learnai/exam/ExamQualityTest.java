package com.learnai.exam;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.course.CourseMarkdown;
import com.learnai.course.CourseReviews;
import com.learnai.course.CourseSection;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * Contrôles éditoriaux automatiques des examens (complètent la relecture humaine, docs/05-redaction-des-cours.md) :
 * indices involontaires et options incompatibles avec le mélange de l'ordre à l'affichage.
 */
class ExamQualityTest {

    /** Au-delà, deviner « la réponse la plus longue » rapporterait des points (hasard : 25 % avec 4 options). */
    static final int MAX_LONGEST_CORRECT_PERCENT = 25;

    /** Options qui dépendent de leur position ou des autres options (l'ordre est mélangé). */
    private static final Pattern POSITIONAL = Pattern.compile(
            "(?i)\\b(all|none|both) of (the )?(above|these|them|the options)\\b|\\b(options?|answers?) [a-d]\\b"
                    + "|\\b(above|previous|following) (option|answer)s?\\b");

    private static Map<String, ExamDefinition> exams;
    /** Registre de relecture livré : un lien confirmé par un expert humain n'est plus jugé par les heuristiques. */
    private static CourseReviews reviews;

    @BeforeAll
    static void read() throws IOException {
        exams = new ExamCatalog(new ObjectMapper(), new PathMatchingResourcePatternResolver(),
                "classpath*:exams/*.json").all();
        reviews = new CourseReviews("classpath:course-reviews.json", "classpath*:courses/*.md", false);
    }

    /** Contrôle d'un lien question -> section {@code order} d'un cours. */
    @FunctionalInterface
    interface LinkCheck {
        boolean test(String courseId, ExamDefinition.Question q, int order, List<CourseSection> sections);
    }

    /**
     * Story #101 : les contrôles par mots ({@link SectionRelevance}) et par sens ({@link SectionSemantics}) sont des
     * APPROXIMATIONS (fréquences de mots dans un petit corpus, pas une compréhension du texte) : seule la relecture
     * humaine tranche. Un lien confirmé par un expert pour son contenu actuel ({@code confirmed}) n'est donc jamais
     * refusé par une heuristique ; les autres doivent la passer. Renvoie les liens refusés (pur).
     */
    static List<String> linksFailing(Map<String, ExamDefinition> exams, java.util.function.Function<String,
            List<CourseSection>> sectionsOf, LinkCheck heuristic, LinkCheck confirmed) {
        List<String> problems = new ArrayList<>();
        for (ExamDefinition exam : exams.values()) {
            List<CourseSection> sections = sectionsOf.apply(exam.courseId());
            for (ExamDefinition.Question q : exam.questions()) {
                if (q.section() != null && !heuristic.test(exam.courseId(), q, q.section(), sections)
                        && !confirmed.test(exam.courseId(), q, q.section(), sections)) {
                    problems.add(exam.courseId() + "/" + q.id() + " -> section " + q.section());
                }
            }
        }
        return problems;
    }

    /** Lien confirmé par un expert humain (registre livré, empreinte du contenu actuel). */
    static boolean confirmedByAnExpert(String courseId, ExamDefinition.Question q, int order,
                                       List<CourseSection> sections) {
        return order >= 1 && order <= sections.size()
                && reviews.sectionLinkConfirmed(courseId, q.id(), q.prompt(), order, sections.get(order - 1).title());
    }

    private static List<CourseSection> sections(String courseId) {
        try {
            return sectionsOf(courseId);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static boolean correctIsStrictlyLongest(ExamDefinition.Question q) {
        int correct = q.options().stream().filter(o -> o.id().equals(q.correctOptionId()))
                .findFirst().orElseThrow().label().length();
        return q.options().stream().filter(o -> !o.id().equals(q.correctOptionId()))
                .allMatch(o -> o.label().length() < correct);
    }

    /**
     * Story #39 : la correction d'une question ratée renvoie vers la section du cours qui enseigne la notion ;
     * chaque question livrée indique donc une section qui existe dans le cours ({@code courses/<courseId>.md}).
     */
    @Test
    void everyQuestionPointsToAnExistingSectionOfItsCourse() throws IOException {
        List<String> problems = new ArrayList<>();
        for (ExamDefinition exam : exams.values()) {
            Resource md = new PathMatchingResourcePatternResolver()
                    .getResource("classpath:courses/" + exam.courseId() + ".md");
            List<CourseSection> sections = CourseMarkdown.split(exam.courseId(),
                    md.getContentAsString(StandardCharsets.UTF_8));
            Set<Integer> orders = new HashSet<>();
            sections.forEach(s -> orders.add(s.order()));
            for (ExamDefinition.Question q : exam.questions()) {
                if (q.section() == null || !orders.contains(q.section())) {
                    problems.add(exam.courseId() + "/" + q.id() + " -> " + q.section());
                }
            }
        }
        assertThat(problems).as("questions without an existing course section").isEmpty();
    }

    private static List<CourseSection> sectionsOf(String courseId) throws IOException {
        Resource md = new PathMatchingResourcePatternResolver().getResource("classpath:courses/" + courseId + ".md");
        return CourseMarkdown.split(courseId, md.getContentAsString(StandardCharsets.UTF_8));
    }

    /**
     * Story #95 : la section liée enseigne vraiment la notion, au sens de {@link SectionRelevance} (elle partage
     * les termes de la question, autant qu'au moins le tiers de la section la plus proche). Si une section est
     * déplacée ou renumérotée, ce test échoue tant que le champ {@code section} de l'examen n'a pas été revu.
     */
    @Test
    void everyQuestionSharesItsKeyTermsWithItsLinkedSection() throws IOException {
        List<String> problems = linksFailing(exams, ExamQualityTest::sections,
                (courseId, q, order, sections) -> SectionRelevance.isRelevant(q, order, sections),
                ExamQualityTest::confirmedByAnExpert);
        assertThat(problems).as("questions linked to a section that does not teach them (shared terms; or have "
                + "the link confirmed by an expert: course-review.py sheet --items / confirm)").isEmpty();
    }

    /** Le contrôle précédent détecte un décalage des numéros de section dans CHAQUE cours livré. */
    @Test
    void shiftingTheSectionNumbersOfAnyCourseIsDetected() throws IOException {
        List<String> undetected = new ArrayList<>();
        for (ExamDefinition exam : exams.values()) {
            List<CourseSection> sections = sectionsOf(exam.courseId());
            boolean detected = exam.questions().stream().anyMatch(q ->
                    !SectionRelevance.isRelevant(q, q.section() % sections.size() + 1, sections));
            if (!detected) {
                undetected.add(exam.courseId());
            }
        }
        assertThat(undetected).as("courses whose section renumbering would go unnoticed").isEmpty();
    }

    /**
     * Story #99 : la section liée est proche de la question par le SENS (analyse sémantique latente,
     * {@link SectionSemantics}), pas seulement par les mots : une section qui cite la notion en passant sans
     * l'enseigner reste loin de la question. Lien refusé si sa proximité est inférieure à
     * {@link #MIN_SEMANTIC_RATIO} fois celle de la section la plus proche du cours.
     */
    @Test
    void everyLinkedSectionIsCloseInMeaningToItsQuestion() throws IOException {
        SectionSemantics semantics = semantics();
        List<String> problems = linksFailing(exams, ExamQualityTest::sections,
                (courseId, q, order, sections) -> isCloseInMeaning(semantics, q, courseId, order),
                ExamQualityTest::confirmedByAnExpert);
        writeTriageReport(semantics);
        assertThat(problems).as("questions linked to a section that is far in meaning (or have the link "
                + "confirmed by an expert: course-review.py sheet --items / confirm)").isEmpty();
    }

    /** Story #101 : l'expert a le dernier mot, même contre les deux heuristiques ; sans lui, elles refusent. */
    @Test
    void aLinkConfirmedByAnExpertIsNeverOverruledByTheHeuristics() {
        LinkCheck alwaysWrong = (courseId, q, order, sections) -> false;
        List<String> refused = linksFailing(exams, ExamQualityTest::sections, alwaysWrong,
                (courseId, q, order, sections) -> false);
        assertThat(refused).hasSize((int) exams.values().stream().flatMap(e -> e.questions().stream())
                .filter(q -> q.section() != null).count());
        assertThat(linksFailing(exams, ExamQualityTest::sections, alwaysWrong,
                (courseId, q, order, sections) -> true)).isEmpty();
        // un lien confirmé ne l'est que pour son contenu actuel (énoncé, numéro et titre de section)
        ExamDefinition exam = exams.get("python-basics");
        ExamDefinition.Question q = exam.questions().get(0);
        assertThat(confirmedByAnExpert("python-basics", q, 99, sections("python-basics"))).isFalse();
    }

    /**
     * Story #101 : rapport de TRI pour la relecture humaine ({@code target/section-link-triage.json}, lu par
     * {@code course-review.py sheet --items}) : pour chaque lien, sa proximité de sens rapportée à la section la
     * plus proche, la section la plus proche, et la part de termes communs ; l'expert commence par les liens les
     * plus douteux. Écrit seulement si le dossier {@code target/} existe (build Maven).
     */
    private static void writeTriageReport(SectionSemantics semantics) throws IOException {
        java.nio.file.Path target = java.nio.file.Path.of("target");
        if (!java.nio.file.Files.isDirectory(target)) {
            return;
        }
        new ObjectMapper().writerWithDefaultPrettyPrinter()
                .writeValue(target.resolve("section-link-triage.json").toFile(), triageReport(semantics, true));
    }

    /** Rapport de tri VERSIONNÉ (story #102), lu par {@code course-review.py} sans build. */
    static final java.nio.file.Path SHIPPED_TRIAGE = java.nio.file.Path.of("src/test/resources/section-link-triage.json");

    /**
     * Story #102 : le rapport de tri est LIVRÉ avec le dépôt (le script de relecture le lit sans build) et correspond
     * au contenu actuel. Story #103 : plus de commande à retenir : hors CI, ce test le RÉGÉNÈRE lui-même s'il est
     * périmé (toute exécution des tests du backend, dont {@code devpilot-verify.sh}, le remet à jour : il suffit de le
     * committer) ; en CI ({@code CI} non vide), en diffusion ({@code LEARNAI_RELEASE=1}) ou avec
     * {@code LEARNAI_TRIAGE_STRICT=1}, un rapport périmé (oublié au commit) fait échouer le test.
     * {@code LEARNAI_UPDATE_TRIAGE=1} force l'écriture. Sans la confirmation des experts (qui change sans toucher au
     * contenu).
     */
    @Test
    void theShippedTriageReportMatchesTheCurrentContent() throws IOException {
        Map<String, Object> report = triageReport(semantics(), false);
        ObjectMapper mapper = new ObjectMapper();
        boolean upToDate = java.nio.file.Files.exists(SHIPPED_TRIAGE)
                && mapper.readTree(SHIPPED_TRIAGE.toFile()).equals(mapper.valueToTree(report));
        boolean force = "1".equals(System.getenv("LEARNAI_UPDATE_TRIAGE"))
                || Boolean.getBoolean("learnai.update-triage");
        if (triageAction(upToDate, force, strictTriage(System.getenv())) == TriageAction.WRITE) {
            java.nio.file.Files.writeString(SHIPPED_TRIAGE,
                    mapper.writerWithDefaultPrettyPrinter().writeValueAsString(report) + "\n");
            if (!upToDate) {
                System.err.println("WARNING: " + SHIPPED_TRIAGE + " was out of date and has been regenerated: "
                        + "commit it with your course or exam change.");
            }
        }
        assertThat(java.nio.file.Files.exists(SHIPPED_TRIAGE)).as(SHIPPED_TRIAGE + " is shipped").isTrue();
        assertThat(mapper.readTree(SHIPPED_TRIAGE.toFile())).as(SHIPPED_TRIAGE + " is out of date (strict mode: CI, "
                + "LEARNAI_RELEASE or LEARNAI_TRIAGE_STRICT): run the backend tests locally, they regenerate it, "
                + "then commit it").isEqualTo(mapper.valueToTree(report));
    }

    /** Que faire du rapport de tri versionné (story #103, pur). */
    enum TriageAction { KEEP, WRITE, FAIL }

    static TriageAction triageAction(boolean upToDate, boolean force, boolean strict) {
        if (force) {
            return TriageAction.WRITE;
        }
        if (upToDate) {
            return TriageAction.KEEP;
        }
        return strict ? TriageAction.FAIL : TriageAction.WRITE;
    }

    /** Mode strict : CI, diffusion publique, ou demandé explicitement (pur). */
    static boolean strictTriage(Map<String, String> env) {
        String ci = env.getOrDefault("CI", "");
        return (!ci.isBlank() && !"false".equalsIgnoreCase(ci) && !"0".equals(ci))
                || "1".equals(env.get("LEARNAI_RELEASE")) || "1".equals(env.get("LEARNAI_TRIAGE_STRICT"));
    }

    @Test
    void aStaleTriageReportIsRegeneratedLocallyButFailsInStrictMode() {
        assertThat(triageAction(true, false, false)).isEqualTo(TriageAction.KEEP);
        assertThat(triageAction(true, false, true)).isEqualTo(TriageAction.KEEP);
        assertThat(triageAction(false, false, false)).isEqualTo(TriageAction.WRITE);
        assertThat(triageAction(false, false, true)).isEqualTo(TriageAction.FAIL);
        assertThat(triageAction(false, true, true)).isEqualTo(TriageAction.WRITE);
        assertThat(strictTriage(Map.of())).isFalse();
        assertThat(strictTriage(Map.of("CI", "true"))).isTrue();
        assertThat(strictTriage(Map.of("CI", "false"))).isFalse();
        assertThat(strictTriage(Map.of("LEARNAI_RELEASE", "1"))).isTrue();
        assertThat(strictTriage(Map.of("LEARNAI_TRIAGE_STRICT", "1"))).isTrue();
    }

    private static Map<String, Object> triageReport(SectionSemantics semantics, boolean withConfirmations)
            throws IOException {
        List<Map<String, Object>> links = new ArrayList<>();
        for (ExamDefinition exam : exams.values()) {
            List<CourseSection> sections = sectionsOf(exam.courseId());
            for (ExamDefinition.Question q : exam.questions()) {
                if (q.section() == null || q.section() < 1 || q.section() > sections.size()) {
                    continue;
                }
                double[] sims = semantics.similarities(q, exam.courseId());
                int closest = 0;
                for (int i = 1; i < sims.length; i++) {
                    closest = sims[i] > sims[closest] ? i : closest;
                }
                int[] shared = SectionRelevance.scores(q, sections);
                int mostShared = java.util.Arrays.stream(shared).max().orElse(0);
                Map<String, Object> link = new java.util.LinkedHashMap<>();
                link.put("courseId", exam.courseId());
                link.put("questionId", q.id());
                link.put("section", q.section());
                link.put("sha256", CourseReviews.itemSha256("link", q.prompt(), String.valueOf(q.section()),
                        sections.get(q.section() - 1).title()));
                link.put("meaningRatio", round(sims[closest] > 0 ? sims[q.section() - 1] / sims[closest] : 0));
                link.put("closestSection", closest + 1);
                link.put("sharedTermsRatio", round(mostShared > 0 ? (double) shared[q.section() - 1] / mostShared : 0));
                if (withConfirmations) {
                    link.put("confirmedByAnExpert", confirmedByAnExpert(exam.courseId(), q, q.section(), sections));
                }
                links.add(link);
            }
        }
        Map<String, Object> report = new java.util.LinkedHashMap<>();
        report.put("minMeaningRatio", MIN_SEMANTIC_RATIO);
        report.put("links", links);
        return report;
    }

    private static double round(double value) {
        return Math.round(value * 1000) / 1000.0;
    }

    /** Le contrôle sémantique détecte, lui aussi, un décalage des numéros de section dans CHAQUE cours livré. */
    @Test
    void shiftingTheSectionNumbersOfAnyCourseIsDetectedByMeaningToo() throws IOException {
        SectionSemantics semantics = semantics();
        List<String> undetected = new ArrayList<>();
        for (ExamDefinition exam : exams.values()) {
            int size = sectionsOf(exam.courseId()).size();
            boolean detected = exam.questions().stream().anyMatch(q ->
                    !isCloseInMeaning(semantics, q, exam.courseId(), q.section() % size + 1));
            if (!detected) {
                undetected.add(exam.courseId());
            }
        }
        assertThat(undetected).as("courses whose section renumbering would go unnoticed").isEmpty();
    }

    /** Proximité minimale de la section liée, en part de la section la plus proche (cosinus latents). */
    static final double MIN_SEMANTIC_RATIO = 0.5;

    /** La section {@code order} est-elle assez proche en SENS de la question (pur) ? */
    static boolean isCloseInMeaning(SectionSemantics semantics, ExamDefinition.Question q, String courseId,
                                    int order) {
        double[] sims = semantics.similarities(q, courseId);
        if (order < 1 || order > sims.length) {
            return false;
        }
        double best = java.util.Arrays.stream(sims).max().orElse(0);
        return best > 0 && sims[order - 1] >= MIN_SEMANTIC_RATIO * best;
    }

    /** Espace sémantique de TOUS les cours livrés (le corpus donne le sens des mots). */
    private static SectionSemantics semantics() throws IOException {
        Map<String, List<CourseSection>> sections = new java.util.TreeMap<>();
        for (Resource md : new PathMatchingResourcePatternResolver().getResources("classpath*:courses/*.md")) {
            String courseId = md.getFilename().substring(0, md.getFilename().length() - ".md".length());
            sections.put(courseId, CourseMarkdown.split(courseId, md.getContentAsString(StandardCharsets.UTF_8)));
        }
        return SectionSemantics.of(sections);
    }

    @Test
    void theCorrectAnswerIsNotGivenAwayByItsLength() {
        int total = 0;
        List<String> longest = new ArrayList<>();
        for (ExamDefinition exam : exams.values()) {
            int inExam = 0;
            // Vrai/faux exclus : leurs deux options sont fixes (« False » est toujours la plus longue).
            List<ExamDefinition.Question> choices = exam.questions().stream()
                    .filter(q -> !q.isShortAnswer() && !q.isTrueFalse()).toList();
            for (ExamDefinition.Question q : choices) {
                total++;
                if (correctIsStrictlyLongest(q)) {
                    longest.add(exam.courseId() + "/" + q.id());
                    inExam++;
                }
            }
            assertThat(inExam * 2).as(exam.courseId() + ": correct answer is the longest option too often")
                    .isLessThanOrEqualTo(choices.size());
        }
        assertThat(total).isGreaterThanOrEqualTo(200);
        assertThat(longest.size() * 100).as("correct answer is the longest option in " + longest)
                .isLessThanOrEqualTo(MAX_LONGEST_CORRECT_PERCENT * total);
    }

    @Test
    void everyExamIsABankLargerThanOneAttempt() {
        assertThat(exams).isNotEmpty();
        exams.values().forEach(exam -> assertThat(exam.questions().size()).as(exam.courseId())
                .isGreaterThanOrEqualTo(ExamDefinition.MIN_BANK_SIZE));
    }

    /**
     * Story #22/#38 : un passage pose 5 à 10 questions, à choix, vrai/faux ET à réponse courte (au moins une de
     * chaque type dans la banque, donc dans chaque passage).
     */
    @Test
    void everyExamMixesMultipleChoiceTrueFalseAndShortAnswerQuestions() {
        assertThat(ExamDefinition.QUESTIONS_PER_ATTEMPT).isBetween(ExamDefinition.MIN_QUESTIONS_PER_ATTEMPT,
                ExamDefinition.MAX_QUESTIONS_PER_ATTEMPT);
        exams.values().forEach(exam -> {
            assertThat(exam.questionsPerAttempt()).as(exam.courseId()).isBetween(
                    ExamDefinition.MIN_QUESTIONS_PER_ATTEMPT, ExamDefinition.MAX_QUESTIONS_PER_ATTEMPT);
            assertThat(exam.questions()).as(exam.courseId()).anyMatch(ExamDefinition.Question::isShortAnswer)
                    .anyMatch(ExamDefinition.Question::isTrueFalse)
                    .anyMatch(q -> q.type() == ExamDefinition.QuestionType.CHOICE);
        });
    }

    /**
     * Story #38 : les vrai/faux d'un examen ne doivent pas avoir toutes la même réponse (sinon « toujours True »
     * rapporterait des points) et sont des affirmations, pas des questions.
     */
    @Test
    void trueFalseQuestionsAreBalancedStatements() {
        int total = 0;
        for (ExamDefinition exam : exams.values()) {
            List<ExamDefinition.Question> tf = exam.questions().stream().filter(ExamDefinition.Question::isTrueFalse)
                    .toList();
            total += tf.size();
            tf.forEach(q -> assertThat(q.prompt().strip()).as(exam.courseId() + "/" + q.id())
                    .endsWith(".").doesNotEndWith("?"));
            if (tf.size() >= 2) {
                assertThat(tf).as(exam.courseId() + ": true/false answers must differ")
                        .anyMatch(q -> ExamDefinition.TRUE.equals(q.correctOptionId()))
                        .anyMatch(q -> ExamDefinition.FALSE.equals(q.correctOptionId()));
            }
        }
        assertThat(total).isGreaterThanOrEqualTo(2 * exams.size());
    }

    /** Une réponse courte ne doit pas figurer dans son propre énoncé (sinon elle est donnée). */
    @Test
    void aShortAnswerIsNotGivenAwayByItsPrompt() {
        exams.values().forEach(exam -> exam.questions().stream().filter(ExamDefinition.Question::isShortAnswer)
                .forEach(q -> q.acceptedAnswers().forEach(a -> assertThat(
                        " " + ExamDefinition.normalizeAnswer(q.prompt().replaceAll("[^\\p{L}\\p{N}._ -]", " ")) + " ")
                        .as(exam.courseId() + "/" + q.id() + " prompt contains " + a)
                        .doesNotContain(" " + ExamDefinition.normalizeAnswer(a) + " "))));
    }

    @Test
    void noOptionDependsOnItsPosition() {
        exams.values().forEach(exam -> exam.questions().forEach(q -> q.options().forEach(o ->
                assertThat(POSITIONAL.matcher(o.label()).find())
                        .as(exam.courseId() + "/" + q.id() + ": " + o.label()).isFalse())));
        assertThat(POSITIONAL.matcher("All of the above").find()).isTrue();
        assertThat(POSITIONAL.matcher("Answer b").find()).isTrue();
        assertThat(POSITIONAL.matcher("Metrics fall below a threshold").find()).isFalse();
    }

    @Test
    void promptsAreDistinctAndExplanationsAddSomething() {
        exams.values().forEach(exam -> {
            Set<String> prompts = new HashSet<>();
            exam.questions().forEach(q -> {
                assertThat(prompts.add(q.prompt().toLowerCase(Locale.ROOT)))
                        .as(exam.courseId() + "/" + q.id() + " duplicate prompt").isTrue();
                assertThat(q.explanation().trim()).as(exam.courseId() + "/" + q.id())
                        .isNotEqualToIgnoringCase(q.prompt().trim());
            });
        });
    }

    @Test
    void duplicateOptionLabelsAreRejectedAtStartup() {
        ExamDefinition.Question q = new ExamDefinition.Question("q", "P?", List.of(
                new ExamDefinition.Option("a", "Same"), new ExamDefinition.Option("b", "same ")), "a", "E");
        ExamDefinition exam = new ExamDefinition("c", List.of(q, q, q));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> exam.validate("c"))
                .hasMessageContaining("labels must be unique");
    }
}
