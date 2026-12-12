package com.learnai.exam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.learnai.exam.ExamDefinition.Option;
import com.learnai.exam.ExamDefinition.Question;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ExamServiceTest {

    private static Question question(String id) {
        return new Question(id, "Prompt " + id, List.of(new Option("a", "A"), new Option("b", "B")), "a",
                "Because.");
    }

    private static final ExamDefinition EXAM = new ExamDefinition("c",
            List.of(question("q1"), question("q2"), question("q3"), question("q4")));

    /**
     * Story #54 : module validé lorsque tous ses examens ont un score >= 70 %. Avec le nombre de questions par
     * tentative, le seuil de 80 % du cours donne exactement la même décision pour chaque score possible.
     */
    @Test
    void passingAnExamIsTheSameAsScoringAtLeastSeventyPercent() {
        int total = ExamDefinition.QUESTIONS_PER_ATTEMPT;
        for (int correct = 0; correct <= total; correct++) {
            boolean seventyPercent = correct * 100 >= ExamService.MODULE_VALIDATION_MIN_SCORE_PERCENT * total;
            assertThat(ExamService.passes(correct, total)).as("%d/%d", correct, total).isEqualTo(seventyPercent);
        }
        assertThat(ExamService.PASS_THRESHOLD_PERCENT)
                .isGreaterThanOrEqualTo(ExamService.MODULE_VALIDATION_MIN_SCORE_PERCENT);
    }

    /** Banque type (story #57) de {@code choices} choix + {@code each} vrai/faux + {@code each} réponses courtes. */
    private static List<Question> typedBank(int choices, int each) {
        List<Question> bank = new java.util.ArrayList<>();
        for (int i = 1; i <= choices; i++) {
            bank.add(question("c" + i));
        }
        for (int i = 1; i <= each; i++) {
            bank.add(Question.trueFalse("t" + i, "Statement " + i + ".", i % 2 == 0, "Because."));
            bank.add(Question.shortAnswer("s" + i, "Answer " + i + "?", List.of("x"), "Because."));
        }
        return bank;
    }

    /** Questions posées par {@code passes} passages tous réussis (aucune ratée), dans l'ordre. */
    private static List<List<String>> successivePasses(List<Question> bank, int passes, long seed) {
        java.util.Random random = new java.util.Random(seed);
        List<ExamAttempt> history = new java.util.ArrayList<>();
        List<List<String>> asked = new java.util.ArrayList<>();
        for (int p = 0; p < passes; p++) {
            List<String> ids = ExamService.draw(bank, history, ExamDefinition.QUESTIONS_PER_ATTEMPT, random).stream()
                    .map(Question::id).toList();
            asked.add(ids);
            history.add(new ExamAttempt(null, "u", "c", java.time.Instant.EPOCH.plusSeconds(3600L * (p + 1)),
                    ids.size(), ids.size(), 100, true, List.of(), ids));
        }
        return asked;
    }

    /**
     * Story #153 : DÉCISION sur le seuil de publication (15, la story #45 demandait 10) : une banque minimale
     * (9 choix, 3 vrai/faux, 3 réponses courtes) donne trois passages de 5 questions SANS AUCUNE répétition (premier
     * essai + deux nouvelles tentatives), chacun avec les trois types ; avec 10 questions, le troisième passage repose
     * forcément des questions déjà vues.
     */
    @Test
    void theMinimumBankGivesThreePassesWithoutAnyRepeatedQuestionWhereTenWouldNot() {
        assertThat(ExamDefinition.MIN_BANK_SIZE)
                .isEqualTo(ExamDefinition.DISTINCT_PASSES * ExamDefinition.QUESTIONS_PER_ATTEMPT).isEqualTo(15)
                .isGreaterThanOrEqualTo(10);
        for (long seed = 0; seed < 20; seed++) {
            List<List<String>> passes = successivePasses(typedBank(9, 3), ExamDefinition.DISTINCT_PASSES, seed);
            java.util.Set<String> all = new java.util.HashSet<>();
            passes.forEach(all::addAll);
            assertThat(all).as("seed %d", seed).hasSize(ExamDefinition.MIN_BANK_SIZE);
            for (List<String> pass : passes) {
                assertThat(pass).hasSize(ExamDefinition.QUESTIONS_PER_ATTEMPT)
                        .anyMatch(id -> id.startsWith("c")).anyMatch(id -> id.startsWith("t"))
                        .anyMatch(id -> id.startsWith("s"));
            }
            List<List<String>> ten = successivePasses(typedBank(6, 2), 3, seed);
            java.util.Set<String> seen = new java.util.HashSet<>(ten.get(0));
            seen.addAll(ten.get(1));
            assertThat(ten.get(2)).as("seed %d", seed).anyMatch(seen::contains);
        }
    }

    @Test
    void theCourseIsValidatedFromEightyPercent() {
        assertThat(ExamService.PASS_THRESHOLD_PERCENT).isEqualTo(80);
        ExamDefinition five = new ExamDefinition("c",
                List.of(question("q1"), question("q2"), question("q3"), question("q4"), question("q5")));
        ExamResult fourOfFive = ExamService.grade(five, Map.of("q1", "a", "q2", "a", "q3", "a", "q4", "a", "q5", "b"));
        assertThat(fourOfFive.scorePercent()).isEqualTo(80);
        assertThat(fourOfFive.passThresholdPercent()).isEqualTo(80);
        assertThat(fourOfFive.passed()).isTrue();
        ExamResult threeOfFive = ExamService.grade(five, Map.of("q1", "a", "q2", "a", "q3", "a", "q4", "b", "q5", "b"));
        assertThat(threeOfFive.scorePercent()).isEqualTo(60);
        assertThat(threeOfFive.passed()).isFalse();
    }

    @Test
    void threeCorrectAnswersOutOfFourAreBelowTheThreshold() {
        ExamResult result = ExamService.grade(EXAM, Map.of("q1", "a", "q2", "a", "q3", "a", "q4", "b"));
        assertThat(result.correct()).isEqualTo(3);
        assertThat(result.scorePercent()).isEqualTo(75);
        assertThat(result.passed()).isFalse(); // 75 % < 80 %
        assertThat(result.validation()).isNull();
        assertThat(result.corrections()).extracting(ExamResult.Correction::correct)
                .containsExactly(true, true, true, false);
        assertThat(result.corrections().get(3).correctOptionId()).isEqualTo("a");
        assertThat(result.corrections().get(3).explanation()).isEqualTo("Because.");
    }

    /** Story #39 : lien vers la section du cours de chaque question, seulement si le cours a cette section. */
    @Test
    void correctionsLinkToTheCourseSectionOfTheirQuestion() {
        ExamDefinition exam = new ExamDefinition("c", List.of(question("q1").withSection(2),
                question("q2").withSection(9), question("q3"), question("q4").withSection(1)));
        ExamResult result = ExamService.grade(exam, List.of("q1", "q2", "q3", "q4"),
                Map.of("q1", "b", "q2", "b", "q3", "a", "q4", "a"), Map.of(1, "Intro", 2, "Details"));
        assertThat(result.corrections()).extracting(ExamResult.Correction::section).containsExactly(
                new ExamResult.SectionLink(2, "Details"), null, null, new ExamResult.SectionLink(1, "Intro"));
        assertThat(result.corrections().get(0).answer()).isEqualTo("b");
        assertThat(result.corrections().get(0).correctOptionId()).isEqualTo("a");
        // Sans titres de sections (cours sans contenu) : aucun lien.
        assertThat(ExamService.grade(exam, Map.of("q1", "b", "q2", "b", "q3", "a", "q4", "a")).corrections())
                .extracting(ExamResult.Correction::section).containsOnlyNulls();
        // Story #101 : un lien confirmé par un expert est signalé comme tel, les autres restent des propositions.
        ExamResult confirmed = ExamService.grade(exam, List.of("q1", "q2", "q3", "q4"),
                Map.of("q1", "b", "q2", "b", "q3", "a", "q4", "a"), Map.of(1, "Intro", 2, "Details"),
                (q, order, title) -> q.id().equals("q4") && order == 1 && title.equals("Intro"));
        assertThat(confirmed.corrections()).extracting(ExamResult.Correction::section).containsExactly(
                new ExamResult.SectionLink(2, "Details", false), null, null,
                new ExamResult.SectionLink(1, "Intro", true));
    }

    @Test
    void aSectionNumberMustBePositive() {
        ExamDefinition exam = new ExamDefinition("c",
                List.of(question("q1"), question("q2"), question("q3").withSection(0)));
        assertThatThrownBy(() -> exam.validate("c")).hasMessageContaining("section");
    }

    @Test
    void twoCorrectAnswersOutOfFourFail() {
        ExamResult result = ExamService.grade(EXAM, Map.of("q1", "a", "q2", "a", "q3", "b", "q4", "b"));
        assertThat(result.passed()).isFalse();
        assertThat(result.scorePercent()).isEqualTo(50);
    }

    @Test
    void missingUnknownOrInvalidAnswersAreRejected() {
        assertThatThrownBy(() -> ExamService.grade(EXAM, Map.of("q1", "a", "q2", "z", "q3", "a", "q9", "a")))
                .isInstanceOfSatisfying(InvalidExamAnswersException.class, e -> assertThat(e.getErrors())
                        .containsOnlyKeys("q2", "q4", "q9"));
        assertThatThrownBy(() -> ExamService.grade(EXAM, null)).isInstanceOf(InvalidExamAnswersException.class);
    }

    @Test
    void definitionsAreValidated() {
        assertThatThrownBy(() -> EXAM.validate("other")).hasMessageContaining("courseId");
        assertThatThrownBy(() -> new ExamDefinition("c", List.of(question("q1"), question("q1"), question("q2")))
                .validate("c")).hasMessageContaining("unique");
        Question wrong = new Question("q3", "P", List.of(new Option("a", "A"), new Option("b", "B")), "c", "E");
        assertThatThrownBy(() -> new ExamDefinition("c", List.of(question("q1"), question("q2"), wrong))
                .validate("c")).hasMessageContaining("correctOptionId");
        assertThatThrownBy(() -> new ExamDefinition("c", List.of(question("q1"))).validate("c"))
                .hasMessageContaining("questions");
    }

    @Test
    void theOrderChangesBetweenAttemptsButNeverTheContent() {
        java.util.Set<List<String>> orders = new java.util.HashSet<>();
        java.util.Set<List<String>> optionOrders = new java.util.HashSet<>();
        for (long seed = 0; seed < 30; seed++) {
            List<ExamResponse.QuestionView> views = ExamService.presentationOrder(EXAM.questions(),
                    java.util.Set.of(), new java.util.Random(seed));
            assertThat(views).extracting(ExamResponse.QuestionView::id)
                    .containsExactlyInAnyOrder("q1", "q2", "q3", "q4");
            views.forEach(v -> assertThat(v.options()).extracting(Option::id).containsExactlyInAnyOrder("a", "b"));
            orders.add(views.stream().map(ExamResponse.QuestionView::id).toList());
            optionOrders.add(views.get(0).options().stream().map(Option::id).toList());
        }
        assertThat(orders).hasSizeGreaterThan(5);
        assertThat(optionOrders).hasSize(2);
    }

    @Test
    void questionsMissedLastTimeArePresentedFirst() {
        for (long seed = 0; seed < 10; seed++) {
            List<String> ids = ExamService.presentationOrder(EXAM.questions(), java.util.Set.of("q2", "q4"),
                    new java.util.Random(seed)).stream().map(ExamResponse.QuestionView::id).toList();
            assertThat(ids.subList(0, 2)).containsExactlyInAnyOrder("q2", "q4");
        }
    }

    @Test
    void theMissedQuestionsOfTheLastAttemptAreRemembered() {
        java.time.Instant t = java.time.Instant.parse("2026-01-01T00:00:00Z");
        List<ExamAttempt> attempts = List.of(
                new ExamAttempt(null, "u", "c", t.plusSeconds(60), 3, 4, 75, true, List.of("q3")),
                new ExamAttempt(null, "u", "c", t, 1, 4, 25, false, List.of("q1", "q2", "q3")));
        assertThat(ExamHistory.missedLastTime(attempts)).containsExactly("q3"); // story #125 : utilisée par draw
        assertThat(ExamHistory.missedLastTime(List.of())).isEmpty();
    }

    // --- Banque de questions (story #88) ---

    private static final List<Question> BANK = java.util.stream.IntStream.rangeClosed(1, 8)
            .mapToObj(i -> question("q" + i)).toList();

    private static final java.time.Instant T0 = java.time.Instant.parse("2026-01-01T00:00:00Z");

    private static ExamAttempt asked(int minutes, List<String> questionIds, List<String> missed) {
        return new ExamAttempt(null, "u", "c", T0.plusSeconds(60L * minutes), 4 - missed.size(), 4,
                (4 - missed.size()) * 25, missed.size() <= 1, missed, questionIds);
    }

    private static List<String> ids(List<Question> questions) {
        return questions.stream().map(Question::id).toList();
    }

    @Test
    void aFirstDrawTakesFourDistinctQuestionsAtRandom() {
        java.util.Set<java.util.Set<String>> draws = new java.util.HashSet<>();
        for (long seed = 0; seed < 30; seed++) {
            List<String> drawn = ids(ExamService.draw(BANK, List.of(), 4, new java.util.Random(seed)));
            assertThat(drawn).hasSize(4).doesNotHaveDuplicates();
            draws.add(java.util.Set.copyOf(drawn));
        }
        assertThat(draws).hasSizeGreaterThan(10);
        assertThat(ExamService.draw(BANK.subList(0, 3), List.of(), 4, new java.util.Random(1))).hasSize(3);
    }

    @Test
    void theMissedQuestionsOfTheLastAttemptComeFirstThenTheOthersThenTheRestOfTheLastAttempt() {
        List<ExamAttempt> history = List.of(
                asked(0, List.of("q1", "q2", "q3", "q4"), List.of()),
                asked(10, List.of("q5", "q6", "q7", "q8"), List.of("q6")));
        for (long seed = 0; seed < 20; seed++) {
            // Story #125 : la question ratée à la dernière tentative est reposée tout de suite (rappel actif),
            // les autres questions de la dernière tentative passent en dernier.
            List<String> drawn = ids(ExamService.draw(BANK, history, 4, new java.util.Random(seed)));
            assertThat(drawn.get(0)).isEqualTo("q6");
            assertThat(drawn.subList(1, 4)).allMatch(id -> List.of("q1", "q2", "q3", "q4").contains(id));
        }
        List<ExamAttempt> partial = List.of(asked(0, List.of("q1", "q2", "q3", "q4"), List.of()));
        assertThat(ids(ExamService.draw(BANK, partial, 4, new java.util.Random(3))))
                .containsExactlyInAnyOrder("q5", "q6", "q7", "q8"); // jamais posées
        // Ratée deux tentatives plus tôt : reposée en premier, avant les jamais posées.
        List<ExamAttempt> older = List.of(
                asked(0, List.of("q1", "q2"), List.of("q2")),
                asked(40, List.of("q3", "q4"), List.of()));
        for (long seed = 0; seed < 20; seed++) {
            List<String> drawn = ids(ExamService.draw(BANK, older, 4, new java.util.Random(seed)));
            assertThat(drawn.get(0)).isEqualTo("q2");
            assertThat(drawn).doesNotContain("q3", "q4", "q1");
        }
        // Banque trop petite : les autres questions de la dernière tentative reviennent après.
        List<ExamAttempt> small = List.of(asked(0, List.of("q1", "q2", "q3", "q4", "q5", "q6"), List.of("q5")));
        for (long seed = 0; seed < 20; seed++) {
            List<String> drawn = ids(ExamService.draw(BANK, small, 4, new java.util.Random(seed)));
            assertThat(drawn.subList(0, 3)).containsExactly("q5", drawn.get(1), drawn.get(2));
            assertThat(drawn.subList(1, 3)).containsExactlyInAnyOrder("q7", "q8");
        }
    }

    /** Story #125 : au plus la moitié du passage reprend des questions ratées ; le reste est différent. */
    @Test
    void atMostHalfOfAnAttemptRepeatsTheQuestionsMissedLastTime() {
        assertThat(ExamService.immediateRecalls(5)).isEqualTo(2);
        assertThat(ExamService.immediateRecalls(4)).isEqualTo(2);
        List<ExamAttempt> allWrong = List.of(asked(0, List.of("q1", "q2", "q3", "q4"),
                List.of("q1", "q2", "q3", "q4")));
        java.util.Set<String> recalledOverSeeds = new java.util.HashSet<>();
        for (long seed = 0; seed < 30; seed++) {
            List<String> drawn = ids(ExamService.draw(BANK, allWrong, 4, new java.util.Random(seed)));
            assertThat(drawn.subList(0, 2)).allMatch(id -> List.of("q1", "q2", "q3", "q4").contains(id));
            assertThat(drawn.subList(2, 4)).allMatch(id -> List.of("q5", "q6", "q7", "q8").contains(id));
            recalledOverSeeds.addAll(drawn.subList(0, 2));
        }
        assertThat(recalledOverSeeds).hasSize(4); // les ratées reposées varient
        // La ratée non reposée l'est au passage suivant (toujours « ratée lors de son dernier passage »).
        List<ExamAttempt> next = List.of(allWrong.get(0),
                asked(10, List.of("q1", "q2", "q5", "q6"), List.of()));
        for (long seed = 0; seed < 20; seed++) {
            assertThat(ids(ExamService.draw(BANK, next, 4, new java.util.Random(seed))).subList(0, 2))
                    .containsExactlyInAnyOrder("q3", "q4");
        }
    }

    @Test
    void theQuestionsAskedLastTimeAndTheQuestionsMissedWhenLastAskedAreKnown() {
        List<ExamAttempt> history = List.of(
                asked(0, List.of("q1", "q2"), List.of("q1", "q2")),
                asked(10, List.of("q2", "q3"), List.of("q3")));
        assertThat(ExamService.askedLastTime(history)).containsExactlyInAnyOrder("q2", "q3");
        assertThat(ExamService.askedLastTime(List.of())).isEmpty();
        // q2 ratée puis réussie : n'est plus « ratée » ; q1 n'a pas été reposée depuis son échec.
        assertThat(ExamService.missedBefore(history)).containsExactlyInAnyOrder("q1", "q3");
    }

    /** Story #100 : une question renommée depuis une tentative garde son historique. */
    @Test
    void aQuestionRenamedSinceTheLastAttemptKeepsItsHistory() {
        List<Question> renamedBank = new java.util.ArrayList<>(BANK);
        Question q6 = BANK.get(5);
        renamedBank.set(5, new Question("q6-renamed", q6.prompt(), q6.options(), q6.correctOptionId(),
                q6.explanation(), q6.type(), q6.acceptedAnswers(), q6.section(), List.of("q6")));
        ExamDefinition renamed = new ExamDefinition("c", renamedBank);
        List<ExamAttempt> history = List.of(
                asked(0, List.of("q5", "q6", "q7", "q8"), List.of("q6")),
                asked(10, List.of("q1", "q2", "q3", "q4"), List.of()));
        List<ExamAttempt> current = ExamService.withCurrentIds(history, renamed);
        assertThat(current.get(0).questionIds()).containsExactly("q5", "q6-renamed", "q7", "q8");
        assertThat(current.get(0).missedQuestionIds()).containsExactly("q6-renamed");
        assertThat(ExamService.missedBefore(current)).containsExactly("q6-renamed");
        for (long seed = 0; seed < 20; seed++) {
            List<String> drawn = ids(ExamService.draw(renamedBank, current, 4, new java.util.Random(seed)));
            assertThat(drawn.get(0)).isEqualTo("q6-renamed"); // ratée, pas « jamais posée »
            assertThat(drawn).containsExactlyInAnyOrder("q5", "q6-renamed", "q7", "q8");
        }
        assertThat(ExamService.withCurrentIds(history, EXAM)).isSameAs(history); // aucun renommage
    }

    @Test
    void legacyAttemptsWithoutAskedQuestionsOnlyCountTheirMissedQuestions() {
        ExamAttempt legacy = new ExamAttempt(null, "u", "c", T0, 3, 4, 75, true, List.of("q2"));
        assertThat(legacy.questionIds()).isNull();
        List<String> drawn = ids(ExamService.draw(BANK, List.of(legacy), 4, new java.util.Random(5)));
        // Story #125 : ratée à la dernière tentative => reposée tout de suite.
        assertThat(drawn).hasSize(4).doesNotHaveDuplicates().startsWith("q2");
        ExamAttempt newer = asked(10, List.of("q5", "q6", "q7", "q8"), List.of());
        for (long seed = 0; seed < 10; seed++) {
            assertThat(ids(ExamService.draw(BANK, List.of(legacy, newer), 4, new java.util.Random(seed))).get(0))
                    .isEqualTo("q2");
        }
    }

    @Test
    void onlyTheDrawnQuestionsAreGraded() {
        ExamDefinition bank = new ExamDefinition("c", BANK);
        ExamResult result = ExamService.grade(bank, List.of("q2", "q5", "q7", "q8"),
                Map.of("q2", "a", "q5", "a", "q7", "a", "q8", "b"));
        assertThat(result.total()).isEqualTo(4);
        assertThat(result.correct()).isEqualTo(3);
        assertThat(result.corrections()).extracting(ExamResult.Correction::questionId)
                .containsExactly("q2", "q5", "q7", "q8");
        assertThatThrownBy(() -> ExamService.grade(bank, List.of("q2", "q5", "q7", "q8"),
                Map.of("q2", "a", "q5", "a", "q7", "a", "q1", "a")))
                .as("a bank question that was not drawn").isInstanceOf(StaleExamException.class);
        assertThatThrownBy(() -> ExamService.grade(bank, List.of("q2", "gone"), Map.of("q2", "a")))
                .as("a drawn question removed from the bank").isInstanceOf(StaleExamException.class);
        assertThatThrownBy(() -> ExamService.grade(bank, List.of("q2", "q5"), Map.of("q2", "a")))
                .isInstanceOfSatisfying(InvalidExamAnswersException.class,
                        e -> assertThat(e.getErrors()).containsOnlyKeys("q5"));
    }

    @Test
    void anAttemptLastsAsLongAsTheQuestionsAsked() {
        assertThat(new ExamDefinition("c", BANK).questionsPerAttempt()).isEqualTo(5);
        assertThat(new ExamDefinition("c", BANK).estimatedMinutes()).isEqualTo(5);
        assertThat(new ExamDefinition("c", BANK.subList(0, 3)).estimatedMinutes()).isEqualTo(3);
    }

    // --- Réponses courtes (story #22) ---

    private static final Question SHORT = Question.shortAnswer("s1", "Which keyword defines a function?",
            List.of("def", "def keyword"), "Functions start with `def`.");

    @Test
    void aShortAnswerIsComparedLeniently() {
        assertThat(SHORT.accepts("def")).isTrue();
        assertThat(SHORT.accepts("  `DEF`. ")).isTrue();
        assertThat(SHORT.accepts("\"def()\"")).isTrue();
        assertThat(SHORT.accepts("def   keyword")).isTrue();
        assertThat(SHORT.accepts("define")).isFalse();
        assertThat(SHORT.accepts("")).isFalse();
        assertThat(SHORT.accepts(null)).isFalse();
        assertThat(ExamDefinition.normalizeAnswer("Self-Attention")).isEqualTo("self attention");
        assertThat(ExamDefinition.normalizeAnswer("-1")).isEqualTo("-1");
        assertThat(ExamDefinition.normalizeAnswer("pd.read_csv()")).isEqualTo("pd.read_csv");
    }

    @Test
    void shortAnswersAreGradedOnTheServerWithTheExpectedAnswer() {
        ExamDefinition exam = new ExamDefinition("c", List.of(question("q1"), question("q2"), SHORT));
        ExamResult result = ExamService.grade(exam, Map.of("q1", "a", "q2", "a", "s1", " Def "));
        assertThat(result.correct()).isEqualTo(3);
        ExamResult.Correction c = result.corrections().get(2);
        assertThat(c.answer()).isEqualTo("Def");
        assertThat(c.correctOptionId()).isNull();
        assertThat(c.expectedAnswer()).isEqualTo("def");
        assertThat(result.corrections().get(0).expectedAnswer()).isNull();

        ExamResult wrong = ExamService.grade(exam, Map.of("q1", "a", "q2", "a", "s1", "lambda"));
        assertThat(wrong.corrections().get(2).correct()).isFalse();
        assertThat(wrong.passed()).isFalse(); // 2/3 = 66 % < 80 %
        assertThatThrownBy(() -> ExamService.grade(exam, Map.of("q1", "a", "q2", "a", "s1", " ")))
                .isInstanceOfSatisfying(InvalidExamAnswersException.class,
                        e -> assertThat(e.getErrors()).containsEntry("s1", "Please type a short answer."));
        assertThatThrownBy(() -> ExamService.grade(exam, Map.of("q1", "a", "q2", "a", "s1",
                "x".repeat(ExamDefinition.MAX_SHORT_ANSWER_LENGTH + 1))))
                .isInstanceOf(InvalidExamAnswersException.class);
    }

    @Test
    void shortAnswerQuestionsAreServedWithoutAnyAnswer() {
        ExamResponse.QuestionView view = ExamService.presentationOrder(List.of(SHORT), java.util.Set.of(),
                new java.util.Random(1)).get(0);
        assertThat(view.type()).isEqualTo(ExamDefinition.QuestionType.SHORT_ANSWER);
        assertThat(view.options()).isEmpty();
        assertThat(view.maxAnswerLength()).isEqualTo(ExamDefinition.MAX_SHORT_ANSWER_LENGTH);
        assertThat(ExamService.presentationOrder(List.of(question("q1")), java.util.Set.of(),
                new java.util.Random(1)).get(0).maxAnswerLength()).isNull();
    }

    @Test
    void everyAttemptContainsEachTypeOfQuestionOfTheBank() {
        List<Question> bank = new java.util.ArrayList<>(BANK);
        bank.add(Question.shortAnswer("s1", "P1?", List.of("one"), "E1"));
        bank.add(Question.shortAnswer("s2", "P2?", List.of("two"), "E2"));
        for (long seed = 0; seed < 40; seed++) {
            List<Question> drawn = ExamService.draw(bank, List.of(), 5, new java.util.Random(seed));
            assertThat(drawn).hasSize(5).doesNotHaveDuplicates();
            // 2 réponses courtes sur 10 : exactement 1 par passage de 5.
            assertThat(drawn).filteredOn(Question::isShortAnswer).hasSize(1);
        }
        // Deux passages réussis successifs couvrent toute la banque, sans répétition.
        for (long seed = 0; seed < 40; seed++) {
            List<String> first = ids(ExamService.draw(bank, List.of(), 5, new java.util.Random(seed)));
            List<String> second = ids(ExamService.draw(bank, List.of(asked(0, first, List.of())), 5,
                    new java.util.Random(seed + 100)));
            assertThat(second).doesNotContainAnyElementsOf(first);
        }
        // Story #125 : après un échec, la tentative suivante repose les ratées puis des questions différentes.
        List<ExamAttempt> history = List.of(asked(0, List.of("q1", "q2", "q3", "q4", "s1"), List.of("q1", "q2")));
        for (long seed = 0; seed < 20; seed++) {
            List<String> drawn = ids(ExamService.draw(bank, history, 5, new java.util.Random(seed)));
            assertThat(drawn).contains("q1", "q2", "s2").doesNotContain("q3", "q4", "s1");
        }
        // Et la suivante repose 2 ratées de la dernière, puis celles ratées à l'avant-dernière.
        List<ExamAttempt> twice = List.of(history.get(0),
                asked(40, List.of("q5", "q6", "q7", "q8", "s2"), List.of("q5", "q6", "q7")));
        for (long seed = 0; seed < 20; seed++) {
            assertThat(ids(ExamService.draw(bank, twice, 5, new java.util.Random(seed))))
                    .contains("q1", "q2", "s1").doesNotContain("s2");
        }
    }

    @Test
    void shortAnswerDefinitionsAreValidated() {
        assertThatThrownBy(() -> new ExamDefinition("c", List.of(question("q1"), question("q2"),
                Question.shortAnswer("s", "P", List.of(), "E"))).validate("c"))
                .hasMessageContaining("acceptedAnswers is required");
        assertThatThrownBy(() -> new ExamDefinition("c", List.of(question("q1"), question("q2"),
                Question.shortAnswer("s", "P", List.of("Def", "`def`"), "E"))).validate("c"))
                .hasMessageContaining("distinct");
        assertThatThrownBy(() -> new ExamDefinition("c", List.of(question("q1"), question("q2"),
                Question.shortAnswer("s", "P", List.of("x".repeat(41)), "E"))).validate("c"))
                .hasMessageContaining("characters");
        assertThatThrownBy(() -> new ExamDefinition("c", List.of(question("q1"), question("q2"),
                new Question("s", "P", List.of(new Option("a", "A")), "a", "E",
                        ExamDefinition.QuestionType.SHORT_ANSWER, List.of("x")))).validate("c"))
                .hasMessageContaining("no options");
        new ExamDefinition("c", List.of(question("q1"), question("q2"), SHORT)).validate("c");
    }

    // ----- Story #38 : questions vrai/faux -----

    @Test
    void trueFalseQuestionsHaveFixedOptionsAndAreGradedServerSide() {
        Question tf = Question.trueFalse("t1", "The sky is green.", false, "It is not.");
        assertThat(tf.type()).isEqualTo(ExamDefinition.QuestionType.TRUE_FALSE);
        assertThat(tf.options()).extracting(Option::id).containsExactly("true", "false");
        assertThat(tf.options()).extracting(Option::label).containsExactly("True", "False");
        ExamDefinition exam = new ExamDefinition("c", List.of(question("q1"), question("q2"), tf));
        exam.validate("c");

        ExamResult right = ExamService.grade(exam, Map.of("q1", "a", "q2", "a", "t1", "false"));
        assertThat(right.correct()).isEqualTo(3);
        assertThat(right.corrections().get(2).correctOptionId()).isEqualTo("false");
        ExamResult wrong = ExamService.grade(exam, Map.of("q1", "a", "q2", "a", "t1", "true"));
        assertThat(wrong.correct()).isEqualTo(2);
        assertThatThrownBy(() -> ExamService.grade(exam, Map.of("q1", "a", "q2", "a", "t1", "yes")))
                .isInstanceOfSatisfying(InvalidExamAnswersException.class,
                        e -> assertThat(e.getErrors()).containsOnlyKeys("t1"));
    }

    @Test
    void trueFalseQuestionsAreServedWithoutTheirAnswerAndInARandomOrder() {
        Question tf = Question.trueFalse("t1", "Python is a language.", true, "Yes.");
        java.util.Set<List<String>> orders = new java.util.HashSet<>();
        java.util.Random random = new java.util.Random(42);
        for (int i = 0; i < 30; i++) {
            ExamResponse.QuestionView view = ExamService.presentationOrder(List.of(tf), java.util.Set.of(),
                    random).get(0);
            assertThat(view.type()).isEqualTo(ExamDefinition.QuestionType.TRUE_FALSE);
            assertThat(view.maxAnswerLength()).isNull();
            orders.add(view.options().stream().map(Option::id).toList());
        }
        assertThat(orders).containsExactlyInAnyOrder(List.of("true", "false"), List.of("false", "true"));
        // Le JSON servi ne contient que {id, prompt, options, type} : aucune trace de la bonne réponse.
        assertThat(ExamResponse.QuestionView.class.getRecordComponents())
                .extracting(java.lang.reflect.RecordComponent::getName)
                .containsExactly("id", "prompt", "options", "type", "maxAnswerLength");
    }

    @Test
    void trueFalseDefinitionsAreValidated() {
        assertThatThrownBy(() -> new ExamDefinition("c", List.of(question("q1"), question("q2"),
                new Question("t", "P.", List.of(), "maybe", "E", ExamDefinition.QuestionType.TRUE_FALSE,
                        List.of()))).validate("c"))
                .hasMessageContaining("\"true\" or \"false\"");
        assertThatThrownBy(() -> new ExamDefinition("c", List.of(question("q1"), question("q2"),
                new Question("t", "P.", List.of(new Option("a", "Yes"), new Option("b", "No")), "a", "E",
                        ExamDefinition.QuestionType.TRUE_FALSE, List.of()))).validate("c"))
                .hasMessageContaining("no options of its own");
    }

    /** Story #98 : anciens identifiants d'une question renommée (reprise de l'historique de sa flashcard). */
    @Test
    void formerIdsOfARenamedQuestionAreValidated() {
        Question renamed = new Question("q3", "P3", List.of(new Option("a", "A"), new Option("b", "B")), "a", "E",
                ExamDefinition.QuestionType.CHOICE, List.of(), null, List.of("old-q3"));
        new ExamDefinition("c", List.of(question("q1"), question("q2"), renamed)).validate("c");
        assertThat(renamed.withSection(2).formerIds()).containsExactly("old-q3");
        assertThat(question("q1").formerIds()).isEmpty();
        Question clash = new Question("q3", "P3", List.of(new Option("a", "A"), new Option("b", "B")), "a", "E",
                ExamDefinition.QuestionType.CHOICE, List.of(), null, List.of("q1"));
        assertThatThrownBy(() -> new ExamDefinition("c", List.of(question("q1"), question("q2"), clash))
                .validate("c")).hasMessageContaining("formerIds");
        Question twice = new Question("q4", "P4", List.of(new Option("a", "A"), new Option("b", "B")), "a", "E",
                ExamDefinition.QuestionType.CHOICE, List.of(), null, List.of("old-q3"));
        assertThatThrownBy(() -> new ExamDefinition("c", List.of(question("q1"), renamed, twice))
                .validate("c")).hasMessageContaining("formerIds");
    }

    @Test
    void everyAttemptMixesChoiceTrueFalseAndShortAnswerQuestions() {
        // Banque livrée type : 8 choix, 2 vrai/faux, 2 réponses courtes => 3 choix + 1 vrai/faux + 1 courte.
        List<Question> bank = new java.util.ArrayList<>(BANK.subList(0, 8));
        bank.add(Question.trueFalse("t1", "S1.", true, "E1"));
        bank.add(Question.trueFalse("t2", "S2.", false, "E2"));
        bank.add(Question.shortAnswer("s1", "P1?", List.of("one"), "E1"));
        bank.add(Question.shortAnswer("s2", "P2?", List.of("two"), "E2"));
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (long seed = 0; seed < 60; seed++) {
            List<Question> drawn = ExamService.draw(bank, List.of(), 5, new java.util.Random(seed));
            assertThat(drawn).hasSize(5).doesNotHaveDuplicates();
            assertThat(drawn).filteredOn(Question::isTrueFalse).hasSize(1);
            assertThat(drawn).filteredOn(Question::isShortAnswer).hasSize(1);
            assertThat(drawn).filteredOn(q -> q.type() == ExamDefinition.QuestionType.CHOICE).hasSize(3);
            seen.addAll(ids(drawn));
        }
        // Tirage aléatoire : sur plusieurs tentatives, toute la banque finit par être posée.
        assertThat(seen).hasSize(bank.size());
    }

    /**
     * Story #113 : correction d'une tentative ENREGISTRÉE avec la banque actuelle : ordre de présentation, question
     * renommée suivie, question retirée omise, réponse devenue invalide simplement fausse (jamais d'erreur).
     */
    @Test
    void aRecordedAttemptIsCorrectedAgainWithTheCurrentBank() {
        List<Question> bank = new java.util.ArrayList<>(BANK);
        Question q6 = BANK.get(5);
        bank.set(5, new Question("q6-renamed", q6.prompt(), q6.options(), q6.correctOptionId(),
                q6.explanation(), q6.type(), q6.acceptedAnswers(), 1, List.of("q6")));
        bank.remove(7); // q8 retirée depuis
        ExamDefinition exam = new ExamDefinition("c", bank);
        ExamAttempt attempt = new ExamAttempt("x", "u", "c", T0, 2, 4, 50, false, List.of("q6", "q8"),
                List.of("q2", "q6", "q8", "q1"), List.of(new ExamAttempt.GivenAnswer("q2", "a"),
                new ExamAttempt.GivenAnswer("q6", "b"), new ExamAttempt.GivenAnswer("q8", "a"),
                new ExamAttempt.GivenAnswer("q1", "z")));
        List<ExamResult.Correction> corrections = ExamService.replay(exam,
                attempt.withCurrentIds(exam.currentIdsByFormerId()), Map.of(1, "Intro"),
                ExamResult.LinkConfirmations.NONE);
        assertThat(corrections).extracting(ExamResult.Correction::questionId)
                .containsExactly("q2", "q6-renamed", "q1");
        assertThat(corrections).extracting(ExamResult.Correction::correct).containsExactly(true, false, false);
        assertThat(corrections.get(1).answer()).isEqualTo("b");
        assertThat(corrections.get(1).section()).isEqualTo(new ExamResult.SectionLink(1, "Intro"));
        assertThat(corrections.get(2).answer()).isEqualTo("z"); // option inconnue : fausse, sans erreur
        assertThat(ExamService.givenAnswers(corrections)).extracting(ExamAttempt.GivenAnswer::questionId)
                .containsExactly("q2", "q6-renamed", "q1");
    }

    /**
     * Story #64 : une tentative enregistrée avec sa COPIE FIGÉE des questions posées est recorrigée avec cette copie :
     * bonne réponse, explication et énoncé changés (ou question retirée) dans la banque depuis sont sans effet.
     */
    @Test
    void aRecordedAttemptWithFrozenQuestionsIgnoresLaterEditsOfTheBank() {
        ExamDefinition original = new ExamDefinition("c", BANK);
        List<String> asked = List.of("q2", "q1");
        List<ExamAdminRequests.AdminQuestion> frozen = ExamService.askedQuestions(original, asked);
        assertThat(frozen).extracting(ExamAdminRequests.AdminQuestion::id).containsExactly("q2", "q1");
        ExamAttempt attempt = new ExamAttempt("x", "u", "c", T0, 1, 2, 50, false, List.of("q1"), asked,
                List.of(new ExamAttempt.GivenAnswer("q2", BANK.get(1).correctOptionId()),
                        new ExamAttempt.GivenAnswer("q1", "z")), frozen);
        List<ExamResult.Correction> before = ExamService.replay(original, attempt, Map.of(),
                ExamResult.LinkConfirmations.NONE);

        List<Question> edited = new java.util.ArrayList<>();
        for (Question q : BANK) {
            if (q.id().equals("q1")) {
                continue; // retirée depuis
            }
            String other = q.options().stream().map(ExamDefinition.Option::id)
                    .filter(o -> !o.equals(q.correctOptionId())).findFirst().orElse(q.correctOptionId());
            edited.add(new Question(q.id(), "Edited " + q.prompt(), q.options(), other, "Edited.", q.type(),
                    q.acceptedAnswers(), q.section(), q.formerIds()));
        }
        List<ExamResult.Correction> after = ExamService.replay(new ExamDefinition("c", edited), attempt, Map.of(),
                ExamResult.LinkConfirmations.NONE);
        assertThat(after).isEqualTo(before);
        assertThat(after).extracting(ExamResult.Correction::questionId).containsExactly("q2", "q1");
        assertThat(after).extracting(ExamResult.Correction::correct).containsExactly(true, false);
        assertThat(attempt.questionsAsAsked()).extracting(Question::prompt)
                .containsExactly(BANK.get(1).prompt(), BANK.get(0).prompt());
    }
}
