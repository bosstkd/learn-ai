package com.learnai.exam;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.course.CourseMarkdown;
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

    @BeforeAll
    static void read() throws IOException {
        exams = new ExamCatalog(new ObjectMapper(), new PathMatchingResourcePatternResolver(),
                "classpath*:exams/*.json").all();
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
        List<String> problems = new ArrayList<>();
        for (ExamDefinition exam : exams.values()) {
            List<CourseSection> sections = sectionsOf(exam.courseId());
            for (ExamDefinition.Question q : exam.questions()) {
                if (q.section() != null && !SectionRelevance.isRelevant(q, q.section(), sections)) {
                    problems.add(exam.courseId() + "/" + q.id() + " -> section " + q.section() + ", shared terms "
                            + java.util.Arrays.toString(SectionRelevance.scores(q, sections)));
                }
            }
        }
        assertThat(problems).as("questions linked to a section that does not teach them").isEmpty();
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
        List<String> problems = new ArrayList<>();
        for (ExamDefinition exam : exams.values()) {
            for (ExamDefinition.Question q : exam.questions()) {
                if (q.section() != null && !isCloseInMeaning(semantics, q, exam.courseId(), q.section())) {
                    problems.add(exam.courseId() + "/" + q.id() + " -> section " + q.section() + ", similarities "
                            + java.util.Arrays.toString(semantics.similarities(q, exam.courseId())));
                }
            }
        }
        assertThat(problems).as("questions linked to a section that is far in meaning").isEmpty();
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
