package com.learnai.exam;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.exam.ExamDefinition.Option;
import com.learnai.exam.ExamDefinition.Question;
import com.learnai.exam.RecallBankSeeder.Action;
import com.learnai.exam.RecallBankSeeder.Step;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Story #111 : import des fichiers de rappel en base, la base faisant foi pour une banque modifiée en ligne. */
class RecallBankSeederTest {

    private static final Instant NOW = Instant.parse("2026-12-06T10:00:00Z");

    private static Question choice(String id, String prompt) {
        return new Question(id, prompt, List.of(new Option("a", "Yes"), new Option("b", "No")), "a", "Because.")
                .withSection(1);
    }

    private static final List<Question> V1 = List.of(choice("q1", "First?"));
    private static final List<Question> V2 = List.of(choice("q1", "First, reworded?"));

    @Test
    void aNewFileIsImportedAndJournaled() {
        Step step = RecallBankSeeder.plan("c", V1, null, NOW);
        assertThat(step.action()).isEqualTo(Action.WRITE);
        assertThat(step.write().editedOnline()).isFalse();
        assertThat(step.write().fileFingerprint()).isEqualTo(step.write().fingerprint());
        assertThat(step.journal()).containsExactly(step.write());
        assertThat(RecallQuestions.questions(step.write().questions())).isEqualTo(V1);
    }

    @Test
    void anUneditedBankFollowsItsFile() {
        RecallBankEntry imported = RecallBankEntry.fromFile("c", V1, NOW);
        assertThat(RecallBankSeeder.plan("c", V1, imported, NOW).action()).isEqualTo(Action.NOTHING);
        Step update = RecallBankSeeder.plan("c", V2, imported, NOW);
        assertThat(update.action()).isEqualTo(Action.WRITE);
        assertThat(update.write().fingerprint()).isEqualTo(RecallQuestions.fingerprintOf(V2));
        assertThat(update.journal()).hasSize(2).first().isEqualTo(imported);
        Step removed = RecallBankSeeder.plan("c", null, imported, NOW);
        assertThat(removed.action()).isEqualTo(Action.DELETE);
        assertThat(removed.journal()).containsExactly(imported);
    }

    @Test
    void theDatabasePrevailsForABankEditedOnline() {
        RecallBankEntry edited = RecallBankEntry.fromFile("c", V1, NOW)
                .editedOnline(List.of(choice("q1", "Edited online?")), NOW, "admin@example.com");
        assertThat(edited.editedOnline()).isTrue();
        assertThat(RecallBankSeeder.plan("c", V1, edited, NOW).action()).as("file unchanged")
                .isEqualTo(Action.NOTHING);
        Step newer = RecallBankSeeder.plan("c", V2, edited, NOW);
        assertThat(newer.action()).isEqualTo(Action.WRITE);
        assertThat(newer.write().questions()).isEqualTo(edited.questions());
        assertThat(newer.write().pendingFileFingerprint()).isEqualTo(RecallQuestions.fingerprintOf(V2));
        assertThat(newer.write().fileUpdatePending()).isTrue();
        assertThat(newer.journal()).as("both versions are kept in the journal").hasSize(2);
        assertThat(RecallBankSeeder.plan("c", V2, newer.write(), NOW).action()).as("already noted")
                .isEqualTo(Action.NOTHING);
        assertThat(RecallBankSeeder.plan("c", null, edited, NOW).action()).as("never deleted")
                .isEqualTo(Action.NOTHING);
    }

    @Test
    void anOnlineEditReportedInTheFileMakesTheBankFollowTheFileAgain() {
        List<Question> online = List.of(choice("q1", "Edited online?"));
        RecallBankEntry edited = RecallBankEntry.fromFile("c", V1, NOW).editedOnline(online, NOW, "a@example.com");
        Step adopted = RecallBankSeeder.plan("c", online, edited, NOW);
        assertThat(adopted.action()).isEqualTo(Action.WRITE);
        assertThat(adopted.write().editedOnline()).isFalse();
        assertThat(adopted.write().fingerprint()).isEqualTo(edited.fingerprint());
    }

    @Test
    void theFingerprintIgnoresDefaultValues() {
        Question trueFalse = Question.trueFalse("t1", "Lists keep order.", true, "They do.").withSection(1);
        List<ExamAdminRequests.AdminQuestion> stored = RecallQuestions.stored(List.of(trueFalse));
        assertThat(stored.get(0).options()).as("true/false options are implicit").isNull();
        assertThat(stored.get(0).type()).isEqualTo("TRUE_FALSE");
        assertThat(RecallQuestions.questions(stored)).containsExactly(trueFalse);
        assertThat(RecallQuestions.stored(List.of(choice("q", "Q?"))).get(0).type()).isNull();
    }
}
