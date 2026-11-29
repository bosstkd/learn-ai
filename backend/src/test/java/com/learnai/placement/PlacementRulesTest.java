package com.learnai.placement;

import static com.learnai.placement.PlacementAnswers.DEFINITION;
import static com.learnai.placement.PlacementAnswers.answers;
import static com.learnai.placement.PlacementAnswers.p;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.placement.PlacementAssessment.DomainAssessment;
import com.learnai.roadmap.RoadmapDefinition;
import com.learnai.roadmap.RoadmapDefinition.CourseDefinition;
import com.learnai.roadmap.RoadmapDefinition.StepDefinition;
import java.io.InputStream;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PlacementRulesTest {

    private static Map<String, List<String>> coursesByStep;

    @BeforeAll
    static void loadRoadmap() throws Exception {
        try (InputStream in = PlacementRulesTest.class.getResourceAsStream("/roadmap/ai-engineer.json")) {
            RoadmapDefinition roadmap = new ObjectMapper().readValue(in, RoadmapDefinition.class);
            coursesByStep = new LinkedHashMap<>();
            for (StepDefinition s : roadmap.steps()) {
                coursesByStep.put(s.id(), s.courses().stream().map(CourseDefinition::id).toList());
            }
        }
    }

    private static PlacementAssessment evaluate(Map<String, String> answers) {
        return PlacementRules.evaluate(DEFINITION, answers, coursesByStep);
    }

    private static List<Mastery> masteries(PlacementAssessment a) {
        return a.domains().stream().map(DomainAssessment::mastery).toList();
    }

    // --- Contraintes du questionnaire -------------------------------------------------------------------

    @Test
    void questionnaireHasAtMost15QuestionsAndTakesLessThan5Minutes() {
        assertThat(DEFINITION.questionCount()).isLessThanOrEqualTo(15).isEqualTo(DEFINITION.questionIds().size());
        assertThat(DEFINITION.totalSeconds()).isLessThan(5 * 60);
        assertThat(QuestionnaireResponse.of(DEFINITION).estimatedMinutes()).isLessThanOrEqualTo(5);
    }

    @Test
    void questionnaireCoversProgrammingMathsMachineLearningAndGoal() {
        assertThat(DEFINITION.domains()).extracting(PlacementDefinition.Domain::id)
                .containsExactly("programming", "math", "ml");
        assertThat(DEFINITION.goalQuestion().options()).hasSizeGreaterThanOrEqualTo(2);
    }

    @Test
    void domainsReferToExistingStepsAndCoursesOfTheRoadmap() {
        for (PlacementDefinition.Domain d : DEFINITION.domains()) {
            assertThat(coursesByStep).containsKey(d.stepId());
            assertThat(coursesByStep.get(d.stepId())).containsAll(d.partialCourses());
        }
        // Les domaines suivent l'ordre des étapes de la roadmap (le niveau compte les domaines consécutifs).
        List<String> stepOrder = List.copyOf(coursesByStep.keySet());
        assertThat(DEFINITION.domains().stream().map(d -> stepOrder.indexOf(d.stepId())).toList()).isSorted();
    }

    @Test
    void publicQuestionnaireDoesNotExposeTheCorrectAnswers() throws Exception {
        String json = new ObjectMapper().writeValueAsString(QuestionnaireResponse.of(DEFINITION));
        assertThat(json).doesNotContain("correct").doesNotContain("\"level\"").doesNotContain("partialCourses");
        assertThat(QuestionnaireResponse.of(DEFINITION).questions()).hasSize(DEFINITION.questionCount());
    }

    @Test
    void rejectsAQuestionnaireWithMoreThan15Questions() {
        PlacementDefinition.Domain d = DEFINITION.domains().get(0);
        List<PlacementDefinition.KnowledgeQuestion> many = new java.util.ArrayList<>();
        for (int i = 0; i < 12; i++) {
            PlacementDefinition.KnowledgeQuestion k = d.knowledge().get(0);
            many.add(new PlacementDefinition.KnowledgeQuestion("q" + i, k.prompt(), 5, k.correctOptionId(), k.options()));
        }
        PlacementDefinition.Domain big = new PlacementDefinition.Domain(d.id(), d.label(), d.stepId(),
                d.partialCourses(), d.selfAssessment(), many);
        PlacementDefinition tooLong = new PlacementDefinition("x", "x", DEFINITION.goalQuestion(),
                List.of(big, DEFINITION.domains().get(1)), DEFINITION.levels());
        assertThatThrownBy(tooLong::validate).hasMessageContaining("at most 15 questions");
    }

    // --- Règle de maîtrise d'un domaine -----------------------------------------------------------------

    @ParameterizedTest(name = "self={0}, correct={1}/3 -> {2}")
    @CsvSource({
            "0, 0, NONE", "0, 3, NONE", "3, 0, NONE", "3, 1, NONE", "2, 1, NONE",
            "1, 2, PARTIAL", "1, 3, PARTIAL", "2, 2, PARTIAL",
            "2, 3, MASTERED", "3, 2, MASTERED", "3, 3, MASTERED"})
    void masteryCombinesSelfAssessmentAndKnowledge(int self, int correct, Mastery expected) {
        assertThat(PlacementRules.mastery(self, correct, 3)).isEqualTo(expected);
    }

    // --- Jeux de réponses types -------------------------------------------------------------------------

    @Test
    void completeBeginnerStartsAtTheBeginningWithNothingValidated() {
        PlacementAssessment a = evaluate(answers("career-change", p(0, 0), p(0, 0), p(0, 0)));
        assertThat(a.level().id()).isEqualTo("BEGINNER");
        assertThat(masteries(a)).containsOnly(Mastery.NONE);
        assertThat(a.coursesToValidate()).isEmpty();
        assertThat(a.goal().id()).isEqualTo("career-change");
    }

    @Test
    void pythonDeveloperSkipsThePythonStep() {
        PlacementAssessment a = evaluate(answers("llm-apps", p(3, 3), p(1, 1), p(0, 0)));
        assertThat(a.level().id()).isEqualTo("PROGRAMMER");
        assertThat(masteries(a)).containsExactly(Mastery.MASTERED, Mastery.NONE, Mastery.NONE);
        assertThat(a.coursesToValidate()).containsExactlyElementsOf(coursesByStep.get("python"));
    }

    @Test
    void scientistWithPythonAndMathsStartsWithMachineLearning() {
        PlacementAssessment a = evaluate(answers("ml-engineer", p(2, 3), p(3, 3), p(1, 1)));
        assertThat(a.level().id()).isEqualTo("QUANTITATIVE");
        assertThat(a.coursesToValidate()).containsExactlyElementsOf(
                concat(coursesByStep.get("python"), coursesByStep.get("mathematics")));
    }

    @Test
    void machineLearningPractitionerStartsWithDeepLearning() {
        PlacementAssessment a = evaluate(answers("llm-apps", p(3, 3), p(3, 2), p(3, 3)));
        assertThat(a.level().id()).isEqualTo("PRACTITIONER");
        assertThat(a.coursesToValidate()).containsExactlyElementsOf(concat(coursesByStep.get("python"),
                concat(coursesByStep.get("mathematics"), coursesByStep.get("machine-learning"))));
        assertThat(a.coursesToValidate()).noneMatch(c -> c.startsWith("dl-") || c.startsWith("llm-"));
    }

    @Test
    void confidentAnswersWithoutEvidenceValidateNothing() {
        PlacementAssessment a = evaluate(answers("understand", p(3, 0), p(3, 1), p(3, 0)));
        assertThat(a.level().id()).isEqualTo("BEGINNER");
        assertThat(a.coursesToValidate()).isEmpty();
    }

    @Test
    void partialKnowledgeValidatesOnlyTheIntroductoryCourses() {
        PlacementAssessment a = evaluate(answers("career-change", p(1, 3), p(2, 2), p(1, 2)));
        assertThat(a.level().id()).isEqualTo("BEGINNER");
        assertThat(masteries(a)).containsOnly(Mastery.PARTIAL);
        assertThat(a.coursesToValidate()).containsExactly(
                "python-basics", "python-data-structures", "math-linear-algebra", "ml-fundamentals");
    }

    @Test
    void masteredDomainAfterAGapValidatesItsCoursesButKeepsTheLevel() {
        PlacementAssessment a = evaluate(answers("ml-engineer", p(0, 1), p(3, 3), p(2, 3)));
        assertThat(a.level().id()).isEqualTo("BEGINNER");
        assertThat(a.coursesToValidate()).containsExactlyElementsOf(
                concat(coursesByStep.get("mathematics"), coursesByStep.get("machine-learning")));
    }

    @Test
    void reportsScoresPerDomain() {
        PlacementAssessment a = evaluate(answers("llm-apps", p(2, 3), p(1, 2), p(0, 1)));
        assertThat(a.domains()).containsExactly(
                new DomainAssessment("programming", "Programming", 2, 3, 3, Mastery.MASTERED),
                new DomainAssessment("math", "Mathematics", 1, 2, 3, Mastery.PARTIAL),
                new DomainAssessment("ml", "Machine learning", 0, 1, 3, Mastery.NONE));
    }

    // --- Réponses invalides -----------------------------------------------------------------------------

    @Test
    void rejectsMissingUnknownOptionAndUnknownQuestion() {
        Map<String, String> answers = new HashMap<>(answers("llm-apps", p(0, 0), p(0, 0), p(0, 0)));
        answers.remove("math-derivative");
        answers.put("goal", "get-rich");
        answers.put("favourite-colour", "blue");
        assertThatThrownBy(() -> evaluate(answers))
                .isInstanceOfSatisfying(InvalidPlacementAnswersException.class, e -> assertThat(e.getErrors())
                        .containsEntry("math-derivative", "Please answer this question.")
                        .containsEntry("goal", "Unknown answer option.")
                        .containsEntry("favourite-colour", "Unknown question.")
                        .hasSize(3));
    }

    @Test
    void rejectsAnEmptyAnswerSheet() {
        assertThatThrownBy(() -> evaluate(null))
                .isInstanceOfSatisfying(InvalidPlacementAnswersException.class,
                        e -> assertThat(e.getErrors()).hasSize(DEFINITION.questionCount()));
    }

    private static List<String> concat(List<String> a, List<String> b) {
        return java.util.stream.Stream.concat(a.stream(), b.stream()).toList();
    }
}
