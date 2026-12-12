package com.learnai.exam;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.exam.ExamDefinition.Option;
import com.learnai.exam.ExamDefinition.Question;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Story #157 : correction d'une tentative antérieure à la copie figée, reconstituée par le journal des versions. */
class ExamAttemptReconstructionTest {

    private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");
    private static final List<Option> OPTIONS = List.of(new Option("a", "Alpha"), new Option("b", "Beta"),
            new Option("c", "Gamma"));

    private static Question question(String id, String prompt, String correct) {
        return new Question(id, prompt, OPTIONS, correct, "Because " + prompt + ".");
    }

    private static ExamQuestionRevision revision(Question q, Instant at) {
        return ExamQuestionRevision.of(ExamQuestion.of("c", 0, q), ExamQuestionRevision.Origin.FILE, at);
    }

    private static ExamAttempt oldAttempt(Instant at) {
        return new ExamAttempt("x", "u", "c", at, 1, 2, 50, false, List.of("q2"), List.of("q1", "q2"),
                List.of(new ExamAttempt.GivenAnswer("q1", "a"), new ExamAttempt.GivenAnswer("q2", "a")));
    }

    @Test
    void theVersionInForceAtTheAttemptIsUsedRatherThanTheCurrentBank() {
        // q1 : bonne réponse « a » à la tentative, « b » depuis ; q2 jamais journalisée => banque actuelle.
        Question q1Then = question("q1", "Old prompt one", "a");
        Question q1Now = question("q1", "New prompt one", "b");
        Question q2Now = question("q2", "Prompt two", "c");
        ExamDefinition current = new ExamDefinition("c", List.of(q1Now, q2Now));
        Instant attemptedAt = T0.plusSeconds(3600);
        List<ExamQuestionRevision> journal = List.of(revision(q1Then, T0),
                revision(q1Now, attemptedAt.plusSeconds(60)));

        ExamAttemptReconstruction.Result rebuilt = ExamAttemptReconstruction.reconstruct(oldAttempt(attemptedAt),
                current, journal);

        assertThat(rebuilt.source()).isEqualTo(ExamAttemptReconstruction.Source.JOURNAL);
        assertThat(rebuilt.attempt().questionsAsAsked()).extracting(Question::prompt)
                .containsExactly("Old prompt one", "Prompt two");
        List<ExamResult.Correction> corrections = ExamService.replay(current, rebuilt.attempt(), Map.of(),
                ExamResult.LinkConfirmations.NONE);
        assertThat(corrections).extracting(ExamResult.Correction::correct).containsExactly(true, false);
        assertThat(corrections.get(0).correctOptionId()).isEqualTo("a");
    }

    @Test
    void withoutJournalTheCurrentBankIsUsedAndRenamedQuestionsKeepTheirIdOfThen() {
        Question renamed = new Question("q1-new", "Prompt one", OPTIONS, "a", "Because.",
                ExamDefinition.QuestionType.CHOICE, List.of(), null, List.of("q1"));
        ExamDefinition current = new ExamDefinition("c", List.of(renamed, question("q3", "Prompt three", "a")));

        ExamAttemptReconstruction.Result rebuilt = ExamAttemptReconstruction.reconstruct(oldAttempt(T0), current,
                List.of());

        assertThat(rebuilt.source()).isEqualTo(ExamAttemptReconstruction.Source.CURRENT_BANK);
        // q2 retirée et jamais journalisée : omise ; q1 renommée : présente sous son identifiant d'alors.
        assertThat(rebuilt.attempt().questionsAsAsked()).extracting(Question::id).containsExactly("q1");
        assertThat(ExamAttemptReconstruction.questionKeys(oldAttempt(T0))).containsExactly("c:q1", "c:q2");
    }

    @Test
    void anAttemptWithAFrozenCopyIsLeftUntouched() {
        ExamDefinition current = new ExamDefinition("c", List.of(question("q1", "P", "a")));
        ExamAttempt frozen = new ExamAttempt("x", "u", "c", T0, 1, 1, 100, true, List.of(), List.of("q1"),
                List.of(new ExamAttempt.GivenAnswer("q1", "a")),
                ExamService.askedQuestions(current, List.of("q1")));
        ExamAttemptReconstruction.Result rebuilt = ExamAttemptReconstruction.reconstruct(frozen, current,
                List.of(revision(question("q1", "Other", "b"), T0.minusSeconds(5))));
        assertThat(rebuilt.source()).isEqualTo(ExamAttemptReconstruction.Source.FROZEN);
        assertThat(rebuilt.attempt()).isSameAs(frozen);
    }

    @Test
    void theLatestVersionRecordedBeforeTheAttemptWins() {
        Question v1 = question("q1", "One", "a");
        Question v2 = question("q1", "Two", "b");
        ExamQuestionRevision older = revision(v1, T0);
        ExamQuestionRevision newer = revision(v2, T0.plusSeconds(10));
        assertThat(ExamAttemptReconstruction.versionAt(List.of(newer, older), "c:q1", T0.plusSeconds(20)))
                .isSameAs(newer);
        assertThat(ExamAttemptReconstruction.versionAt(List.of(newer, older), "c:q1", T0.plusSeconds(5)))
                .isSameAs(older);
        assertThat(ExamAttemptReconstruction.versionAt(List.of(newer, older), "c:q1", T0.minusSeconds(1))).isNull();
    }
}
