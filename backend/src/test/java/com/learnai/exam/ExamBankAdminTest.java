package com.learnai.exam;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Story #30 : banque entière éditée en ligne (fonctions pures). */
class ExamBankAdminTest {

    private static ExamDefinition.Question choice(String id) {
        return new ExamDefinition.Question(id, "Prompt " + id + "?", List.of(new ExamDefinition.Option("a", "A"),
                new ExamDefinition.Option("b", "B")), "a", "Because.");
    }

    @Test
    void keptQuestionsKeepTheirFileFingerprintAndNewOnesAreEnteredInTheDatabase() {
        ExamQuestion fromFile = ExamQuestion.of("c", 0, choice("q1"));
        List<ExamQuestion> plan = ExamBankAdmin.plan("c", List.of(choice("q2"), choice("q1")),
                Map.of("q1", fromFile));
        assertThat(plan).extracting(ExamQuestion::questionId).containsExactly("q2", "q1");
        assertThat(plan).extracting(ExamQuestion::position).containsExactly(0, 1);
        assertThat(plan.get(0).sourceSha256()).isNull();
        assertThat(plan.get(1).sourceSha256()).isEqualTo(fromFile.sourceSha256());
    }

    @Test
    void theBankFingerprintChangesWithAnyQuestion() {
        List<ExamQuestion> bank = ExamQuestion.bankOf(new ExamDefinition("c", List.of(choice("q1"), choice("q2"))));
        assertThat(ExamBankAdmin.fingerprintOf(bank)).isEqualTo(ExamBankAdmin.fingerprintOf(List.copyOf(bank)));
        assertThat(ExamBankAdmin.fingerprintOf(bank)).isNotEqualTo(ExamBankAdmin.fingerprintOf(bank.subList(0, 1)));
        assertThat(ExamBankAdmin.fingerprintOf(List.of())).hasSize(64);
    }
}
