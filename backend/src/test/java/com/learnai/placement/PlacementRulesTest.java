package com.learnai.placement;

import static com.learnai.placement.PlacementAnswers.DEFINITION;
import static com.learnai.placement.PlacementAnswers.answers;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.placement.PlacementAssessment.DomainAssessment;
import com.learnai.roadmap.RoadmapDefinition;
import com.learnai.roadmap.RoadmapDefinition.CourseDefinition;
import com.learnai.roadmap.RoadmapDefinition.StepDefinition;
import java.io.InputStream;
import java.util.ArrayList;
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
    void questionnaireHas10To21QuestionsAndTakesLessThan10Minutes() {
        assertThat(DEFINITION.questionCount()).isBetween(10, 21).isEqualTo(DEFINITION.questionIds().size());
        assertThat(DEFINITION.totalSeconds()).isLessThan(10 * 60);
        assertThat(QuestionnaireResponse.of(DEFINITION).estimatedMinutes()).isLessThan(10);
    }

    @Test
    void questionBankCoversPythonMathsMachineLearningAndDeepLearning() {
        assertThat(DEFINITION.domains()).extracting(PlacementDefinition.Domain::id)
                .containsExactly("programming", "math", "ml", "dl");
        assertThat(DEFINITION.domains()).extracting(PlacementDefinition.Domain::stepId)
                .containsExactly("python", "mathematics", "machine-learning", "deep-learning");
        assertThat(DEFINITION.domains()).allSatisfy(d -> assertThat(d.knowledge()).hasSize(5));
        assertThat(DEFINITION.questionCount()).isEqualTo(21);
        assertThat(DEFINITION.totalSeconds()).isLessThan(10 * 60);
        assertThat(DEFINITION.levels()).hasSize(DEFINITION.domains().size() + 1);
        assertThat(DEFINITION.goalQuestion().options()).hasSizeGreaterThanOrEqualTo(2);
    }

    @Test
    void everyKnowledgeQuestionOffersIDontKnow() {
        DEFINITION.domains().forEach(d -> d.knowledge().forEach(k -> {
            assertThat(k.options()).extracting(PlacementDefinition.Option::id).contains("idk");
            assertThat(k.correctOptionId()).isNotEqualTo("idk");
        }));
    }

    @Test
    void domainsReferToExistingStepsOfTheRoadmapInOrder() {
        for (PlacementDefinition.Domain d : DEFINITION.domains()) {
            assertThat(coursesByStep).containsKey(d.stepId());
        }
        // Les domaines suivent l'ordre des étapes de la roadmap (le niveau compte les domaines consécutifs).
        List<String> stepOrder = List.copyOf(coursesByStep.keySet());
        assertThat(DEFINITION.domains().stream().map(d -> stepOrder.indexOf(d.stepId())).toList()).isSorted();
    }

    @Test
    void publicQuestionnaireDoesNotExposeTheCorrectAnswers() throws Exception {
        QuestionnaireResponse publicView = QuestionnaireResponse.of(DEFINITION);
        String json = new ObjectMapper().writeValueAsString(publicView);
        assertThat(json).doesNotContain("correct").doesNotContain("stepId");
        assertThat(publicView.questions()).hasSize(DEFINITION.questionCount());
        assertThat(publicView.masteryThresholdPercent()).isEqualTo(80);
    }

    @Test
    void rejectsAQuestionnaireWithMoreThan21Questions() {
        List<PlacementDefinition.KnowledgeQuestion> many = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            many.add(copy(DEFINITION.domains().get(0).knowledge().get(0), "q" + i, 5));
        }
        assertThatThrownBy(() -> withFirstDomain(many).validate()).hasMessageContaining("between 10 and 21 questions");
    }

    @Test
    void rejectsAQuestionnaireWithFewerThan10Questions() {
        PlacementDefinition.Domain d = DEFINITION.domains().get(0);
        PlacementDefinition tooShort = new PlacementDefinition("x", "x", DEFINITION.goalQuestion(),
                List.of(d), DEFINITION.levels().subList(0, 2));
        assertThatThrownBy(tooShort::validate).hasMessageContaining("between 10 and 21 questions");
    }

    @Test
    void fiveQuestionsPerDomainAreTheMinimumToTolerateOneMistakeAt80Percent() {
        assertThat(PlacementDefinition.MIN_KNOWLEDGE_PER_DOMAIN).isEqualTo(5);
        int n = PlacementDefinition.MIN_KNOWLEDGE_PER_DOMAIN;
        assertThat(PlacementRules.mastery(n - 1, n)).isEqualTo(Mastery.MASTERED);
        assertThat(PlacementRules.mastery(n - 2, n)).isEqualTo(Mastery.NONE);
        // À 5 questions, la règle des 80 % et la tolérance d'une erreur coïncident.
        assertThat(PlacementRules.MASTERY_THRESHOLD_PERCENT * n).isEqualTo(100 * (n - PlacementRules.TOLERATED_ERRORS_PER_DOMAIN));
        // Le questionnaire livré tolère donc une erreur par thème.
        DEFINITION.domains().forEach(d -> assertThat(PlacementRules.mastery(d.knowledge().size() - 1,
                d.knowledge().size())).isEqualTo(Mastery.MASTERED));
    }

    @Test
    void rejectsADomainWithTooFewQuestionsToTolerateOneMistake() {
        List<PlacementDefinition.KnowledgeQuestion> three = DEFINITION.domains().get(0).knowledge().subList(0, 3);
        // 3 questions dans le premier thème (total suffisant grâce aux autres) : refusé.
        PlacementDefinition d = withFirstDomain(three);
        assertThatThrownBy(d::validate).hasMessageContaining("at least 5 knowledge questions");
    }

    @Test
    void rejectsAQuestionnaireOf10MinutesOrMore() {
        List<PlacementDefinition.KnowledgeQuestion> slow = DEFINITION.domains().get(0).knowledge().stream()
                .map(k -> copy(k, k.id(), 200)).toList();
        assertThatThrownBy(() -> withFirstDomain(slow).validate()).hasMessageContaining("under 10 minutes");
    }

    // --- Règle de seuil (80 %) ---------------------------------------------------------------------------

    @ParameterizedTest(name = "{0}/{1} correct -> {2}")
    @CsvSource({
            "0, 3, NONE", "1, 3, NONE", "2, 3, MASTERED", "3, 3, MASTERED",
            "2, 4, NONE", "3, 4, MASTERED", "4, 4, MASTERED",
            "0, 1, NONE", "1, 1, MASTERED", "1, 2, NONE", "2, 2, MASTERED",
            "3, 5, NONE", "4, 5, MASTERED", "5, 5, MASTERED",
            "7, 9, NONE", "8, 10, MASTERED", "79, 100, NONE", "80, 100, MASTERED",
            "0, 0, NONE"})
    void moduleIsMasteredFrom80PercentOrWithOneMistakeFrom3Questions(int correct, int total, Mastery expected) {
        assertThat(PlacementRules.mastery(correct, total)).isEqualTo(expected);
    }

    @Test
    void oneMistakeIsToleratedFrom3QuestionsOnly() {
        assertThat(PlacementRules.isMastered(2, 3)).isTrue();
        assertThat(PlacementRules.isMastered(1, 3)).isFalse();
        assertThat(PlacementRules.isMastered(4, 5)).isTrue();
        assertThat(PlacementRules.isMastered(3, 5)).isFalse();
        // En dessous de 3 questions : règle des 80 % seule.
        assertThat(PlacementRules.isMastered(1, 1)).isTrue();
        assertThat(PlacementRules.isMastered(0, 1)).isFalse();
        assertThat(PlacementRules.isMastered(2, 2)).isTrue();
        assertThat(PlacementRules.isMastered(1, 2)).isFalse();
        assertThat(PlacementRules.isMastered(0, 0)).isFalse();
    }

    @ParameterizedTest(name = "{0}/{1} -> {2} %")
    @CsvSource({"0, 3, 0", "1, 3, 33", "2, 3, 66", "3, 3, 100", "4, 5, 80", "0, 0, 0"})
    void scoreIsRoundedDown(int correct, int total, int expected) {
        assertThat(PlacementRules.scorePercent(correct, total)).isEqualTo(expected);
    }

    @Test
    void thresholdIs80Percent() {
        assertThat(PlacementRules.MASTERY_THRESHOLD_PERCENT).isEqualTo(80);
    }

    // --- Jeux de réponses types -------------------------------------------------------------------------

    @Test
    void completeBeginnerStartsAtTheBeginningWithNothingValidated() {
        PlacementAssessment a = evaluate(answers("career-change", 0, 0, 0, 0));
        assertThat(a.level().id()).isEqualTo("BEGINNER");
        assertThat(masteries(a)).containsOnly(Mastery.NONE);
        assertThat(a.coursesToValidate()).isEmpty();
        assertThat(a.goal().id()).isEqualTo("career-change");
    }

    @Test
    void scoreBelowTheThresholdValidatesNothing() {
        // 3/5 = 60 % sur chaque thème : sous le seuil de 80 %.
        PlacementAssessment a = evaluate(answers("understand", 3, 3, 3, 3));
        assertThat(a.level().id()).isEqualTo("BEGINNER");
        assertThat(a.domains()).extracting(DomainAssessment::scorePercent).containsOnly(60);
        assertThat(a.coursesToValidate()).isEmpty();
    }

    @Test
    void pythonDeveloperSkipsThePythonModule() {
        // 4/5 = 80 % : une erreur est tolérée.
        PlacementAssessment a = evaluate(answers("llm-apps", 4, 1, 0, 0));
        assertThat(a.level().id()).isEqualTo("PROGRAMMER");
        assertThat(masteries(a)).containsExactly(Mastery.MASTERED, Mastery.NONE, Mastery.NONE, Mastery.NONE);
        assertThat(a.coursesToValidate()).containsExactlyElementsOf(coursesByStep.get("python"));
    }

    @Test
    void pythonAndMathsStartWithMachineLearning() {
        PlacementAssessment a = evaluate(answers("ml-engineer", 5, 4, 3, 0));
        assertThat(a.level().id()).isEqualTo("QUANTITATIVE");
        assertThat(a.coursesToValidate()).containsExactlyElementsOf(
                concat(coursesByStep.get("python"), coursesByStep.get("mathematics")));
    }

    @Test
    void machineLearningPractitionerStartsWithDeepLearning() {
        PlacementAssessment a = evaluate(answers("llm-apps", 5, 5, 4, 1));
        assertThat(a.level().id()).isEqualTo("PRACTITIONER");
        assertThat(a.coursesToValidate()).containsExactlyElementsOf(concat(coursesByStep.get("python"),
                concat(coursesByStep.get("mathematics"), coursesByStep.get("machine-learning"))));
        assertThat(a.coursesToValidate()).noneMatch(c -> c.startsWith("dl-") || c.startsWith("llm-"));
    }

    @Test
    void allFourThemesMasteredStartWithLargeLanguageModels() {
        PlacementAssessment a = evaluate(answers("llm-apps", 5, 5, 5, 5));
        assertThat(a.level().id()).isEqualTo("DEEP_LEARNER");
        assertThat(a.coursesToValidate()).containsAll(coursesByStep.get("deep-learning"))
                .noneMatch(c -> c.startsWith("llm-") || c.startsWith("mlops-"));
    }

    @Test
    void masteredThemeAfterAGapValidatesItsModuleButKeepsTheLevel() {
        PlacementAssessment a = evaluate(answers("ml-engineer", 1, 5, 5, 0));
        assertThat(a.level().id()).isEqualTo("BEGINNER");
        assertThat(a.coursesToValidate()).containsExactlyElementsOf(
                concat(coursesByStep.get("mathematics"), coursesByStep.get("machine-learning")));
    }

    @Test
    void reportsScoresPerTheme() {
        PlacementAssessment a = evaluate(answers("llm-apps", 5, 4, 3, 0));
        assertThat(a.domains()).containsExactly(
                new DomainAssessment("programming", "Programming", "python", 5, 5, 100, Mastery.MASTERED),
                new DomainAssessment("math", "Mathematics", "mathematics", 4, 5, 80, Mastery.MASTERED),
                new DomainAssessment("ml", "Machine learning", "machine-learning", 3, 5, 60, Mastery.NONE),
                new DomainAssessment("dl", "Deep learning", "deep-learning", 0, 5, 0, Mastery.NONE));
    }

    @Test
    void wrongAnswersCountLikeIDontKnow() {
        Map<String, String> answers = new HashMap<>(answers("llm-apps", 4, 0, 0, 0));
        answers.put("programming-len", "four");
        PlacementAssessment a = evaluate(answers);
        assertThat(a.domains().get(0).correctAnswers()).isEqualTo(3);
        assertThat(a.domains().get(0).mastery()).isEqualTo(Mastery.NONE);
    }

    // --- Réponses invalides -----------------------------------------------------------------------------

    @Test
    void rejectsMissingUnknownOptionAndUnknownQuestion() {
        Map<String, String> answers = new HashMap<>(answers("llm-apps", 0, 0, 0, 0));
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

    private static PlacementDefinition.KnowledgeQuestion copy(PlacementDefinition.KnowledgeQuestion k, String id,
                                                              int seconds) {
        return new PlacementDefinition.KnowledgeQuestion(id, k.prompt(), seconds, k.correctOptionId(), k.options());
    }

    private static PlacementDefinition withFirstDomain(List<PlacementDefinition.KnowledgeQuestion> knowledge) {
        PlacementDefinition.Domain d = DEFINITION.domains().get(0);
        List<PlacementDefinition.Domain> domains = new ArrayList<>(DEFINITION.domains());
        domains.set(0, new PlacementDefinition.Domain(d.id(), d.label(), d.stepId(), knowledge));
        return new PlacementDefinition("x", "x", DEFINITION.goalQuestion(), domains, DEFINITION.levels());
    }

    private static List<String> concat(List<String> a, List<String> b) {
        return java.util.stream.Stream.concat(a.stream(), b.stream()).toList();
    }
}
