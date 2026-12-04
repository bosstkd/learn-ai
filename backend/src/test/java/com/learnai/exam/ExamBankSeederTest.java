package com.learnai.exam;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Story #99 : règle d'import des fichiers d'examen dans la banque en base, qui fait foi. */
class ExamBankSeederTest {

    private static final ExamQuestion A = ExamQuestion.of("c", 0, ExamDefinition.Question.trueFalse("a",
            "Statement a.", true, "Because a."));
    private static final ExamQuestion B = ExamQuestion.of("c", 1, ExamDefinition.Question.trueFalse("b",
            "Statement b.", false, "Because b."));

    private static ExamQuestion edited(ExamQuestion q) {
        return new ExamQuestion(q.id(), q.courseId(), q.questionId(), q.position(), q.type(), "Edited.", q.options(),
                q.correctOptionId(), q.acceptedAnswers(), q.explanation(), q.section(), q.formerIds(),
                q.sourceSha256());
    }

    @Test
    void theFingerprintCoversTheContentOnly() {
        assertThat(A.sourceSha256()).hasSize(64).isEqualTo(A.fingerprint());
        assertThat(A.withSource(null).fingerprint()).isEqualTo(A.fingerprint());
        assertThat(edited(A).fingerprint()).isNotEqualTo(A.fingerprint());
        assertThat(edited(A).editedInDatabase()).isTrue();
        assertThat(A.editedInDatabase()).isFalse();
        assertThat(A.withSource(null).editedInDatabase()).as("authored in the database").isFalse();
    }

    @Test
    void newQuestionsAreInsertedAndUnchangedFilesWriteNothing() {
        ExamBankSeeder.Plan plan = ExamBankSeeder.plan(List.of(A, B), Map.of(A.id(), A));
        assertThat(plan.write()).containsExactly(B);
        assertThat(plan.delete()).isEmpty();
    }

    @Test
    void anEditMadeInTheDatabaseIsKeptWhileItsFileIsUnchanged() {
        ExamBankSeeder.Plan plan = ExamBankSeeder.plan(List.of(A), Map.of(A.id(), edited(A)));
        assertThat(plan.write()).isEmpty();
        assertThat(plan.keptEdits()).containsExactly(A.id());
    }

    @Test
    void aNewFileVersionWinsAndIsReported() {
        ExamQuestion stale = edited(A).withSource("f".repeat(64));
        ExamBankSeeder.Plan plan = ExamBankSeeder.plan(List.of(A), Map.of(A.id(), stale));
        assertThat(plan.write()).containsExactly(A);
        assertThat(plan.overwrittenEdits()).containsExactly(A.id());
        // question importée avant la story (sans empreinte) : remplacée par le fichier, sans alerte
        ExamBankSeeder.Plan legacy = ExamBankSeeder.plan(List.of(A), Map.of(A.id(), A.withSource(null)));
        assertThat(legacy.write()).containsExactly(A);
        assertThat(legacy.overwrittenEdits()).isEmpty();
    }

    @Test
    void onlyQuestionsComingFromAFileAreDeletedWhenTheyLeaveIt() {
        ExamQuestion authored = B.withSource(null);
        ExamBankSeeder.Plan plan = ExamBankSeeder.plan(List.of(), Map.of(A.id(), A, B.id(), authored));
        assertThat(plan.delete()).containsExactly(A.id());
    }
}
