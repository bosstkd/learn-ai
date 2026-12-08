package com.learnai.exam;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.HashMap;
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
        assertThat(plan.overwrittenEdits()).as("no known base: the file wins").containsOnlyKeys(A.id());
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

    // --- Story #101 : trace et fusion à trois voies des modifications faites en base ---

    private static final Instant NOW = Instant.parse("2026-12-04T10:00:00Z");

    private static ExamQuestion choice(String prompt, String explanation, String correct) {
        return ExamQuestion.of("c", 0, new ExamDefinition.Question("q", prompt,
                List.of(new ExamDefinition.Option("a", "Alpha"), new ExamDefinition.Option("b", "Beta")), correct,
                explanation));
    }

    private static ExamQuestion inDatabase(ExamQuestion base, String prompt, String explanation, String correct) {
        return new ExamQuestion(base.id(), base.courseId(), base.questionId(), base.position(), base.type(), prompt,
                base.options(), correct, base.acceptedAnswers(), explanation, base.section(), base.formerIds(),
                base.sourceSha256());
    }

    private static Map<String, ExamQuestionRevision> journalOf(ExamQuestion... versions) {
        Map<String, ExamQuestionRevision> journal = new HashMap<>();
        for (ExamQuestion v : versions) {
            ExamQuestionRevision r = ExamQuestionRevision.of(v, ExamQuestionRevision.Origin.FILE, NOW);
            journal.put(r.id(), r);
        }
        return journal;
    }

    @Test
    void aDatabaseEditIsMergedWithANewFileVersionThatChangedAnotherField() {
        ExamQuestion base = choice("Old prompt?", "Old explanation.", "a");
        ExamQuestion db = inDatabase(base, "Prompt fixed in MongoDB?", "Old explanation.", "a");
        ExamQuestion file = choice("Old prompt?", "Better explanation from the file.", "a");

        ExamBankSeeder.Plan plan = ExamBankSeeder.plan(List.of(file), Map.of(db.id(), db), journalOf(base), NOW);

        assertThat(plan.mergedEdits()).containsExactly(file.id());
        assertThat(plan.overwrittenEdits()).isEmpty();
        ExamQuestion merged = plan.write().get(0);
        assertThat(merged.prompt()).isEqualTo("Prompt fixed in MongoDB?");
        assertThat(merged.explanation()).isEqualTo("Better explanation from the file.");
        assertThat(merged.sourceSha256()).as("imported from the new file version").isEqualTo(file.sourceSha256());
        assertThat(merged.editedInDatabase()).as("still differs from the file: still listed").isTrue();
        assertThat(plan.journal()).as("the database version and the new file version are traced")
                .extracting(ExamQuestionRevision::origin, ExamQuestionRevision::fingerprint)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple(ExamQuestionRevision.Origin.DATABASE, db.fingerprint()),
                        org.assertj.core.groups.Tuple.tuple(ExamQuestionRevision.Origin.FILE, file.fingerprint()));
        // relancé avec ce journal : plus rien à inscrire, la fusion tient (fichier inchangé)
        Map<String, ExamQuestionRevision> journal = journalOf(base);
        plan.journal().forEach(r -> journal.put(r.id(), r));
        ExamBankSeeder.Plan again = ExamBankSeeder.plan(List.of(file), Map.of(merged.id(), merged), journal, NOW);
        assertThat(again.write()).isEmpty();
        assertThat(again.keptEdits()).containsExactly(file.id());
        assertThat(again.journal()).extracting(ExamQuestionRevision::fingerprint).containsExactly(merged.fingerprint());
    }

    @Test
    void aConflictIsSettledForTheReviewedFileAndReported() {
        ExamQuestion base = choice("Old prompt?", "Old explanation.", "a");
        ExamQuestion db = inDatabase(base, "Database prompt?", "Old explanation.", "b");
        ExamQuestion file = choice("File prompt?", "Old explanation.", "a");

        ExamBankSeeder.Plan plan = ExamBankSeeder.plan(List.of(file), Map.of(db.id(), db), journalOf(base), NOW);

        assertThat(plan.overwrittenEdits()).containsEntry(file.id(), List.of("prompt"));
        ExamQuestion written = plan.write().get(0);
        assertThat(written.prompt()).isEqualTo("File prompt?");
        assertThat(written.correctOptionId()).as("changed in the database only: kept").isEqualTo("b");
        assertThat(plan.journal()).extracting(ExamQuestionRevision::content).contains(db);
        // story #102 : le conflit est soumis à l'arbitrage d'un administrateur
        assertThat(plan.conflicts()).singleElement().satisfies(c -> {
            assertThat(c.id()).isEqualTo(file.id());
            assertThat(c.fields()).containsExactly("prompt");
            assertThat(c.databaseRevisionId()).isEqualTo(ExamQuestionRevision.idOf(db.id(), db.fingerprint()));
            assertThat(c.mergedFingerprint()).isEqualTo(written.fingerprint());
        });
        // arbitrage : rétablir le champ de la base sur la version écrite
        ExamQuestion restored = ExamQuestionMerge.withFields(written, db, List.of("prompt"));
        assertThat(restored.prompt()).isEqualTo("Database prompt?");
        assertThat(restored.correctOptionId()).isEqualTo("b");
        assertThat(restored.sourceSha256()).isEqualTo(written.sourceSha256());
        assertThat(restored.editedInDatabase()).isTrue();
    }

    @Test
    void aConflictWithoutKnownBaseListsTheFieldsThatDiffer() {
        ExamQuestion stale = edited(A).withSource("f".repeat(64));
        ExamBankSeeder.Plan plan = ExamBankSeeder.plan(List.of(A), Map.of(A.id(), stale), Map.of(), NOW);
        assertThat(plan.conflicts()).singleElement()
                .satisfies(c -> assertThat(c.fields()).containsExactly("prompt"));
        assertThat(ExamBankSeeder.plan(List.of(A), Map.of(A.id(), A)).conflicts()).isEmpty();
    }

    @Test
    void aFileThatAdoptsTheDatabaseEditEndsTheEdit() {
        ExamQuestion base = choice("Old prompt?", "Old explanation.", "a");
        ExamQuestion db = inDatabase(base, "Fixed prompt?", "Old explanation.", "a");
        ExamQuestion file = choice("Fixed prompt?", "Old explanation.", "a");

        ExamBankSeeder.Plan plan = ExamBankSeeder.plan(List.of(file), Map.of(db.id(), db), journalOf(base), NOW);

        assertThat(plan.adoptedEdits()).containsExactly(file.id());
        assertThat(plan.write()).containsExactly(file);
        assertThat(file.editedInDatabase()).isFalse();
    }

    @Test
    void anEditedQuestionRemovedFromItsFileIsTracedBeforeItsDeletion() {
        ExamQuestion db = inDatabase(A, "Edited before removal.", A.explanation(), A.correctOptionId());
        ExamBankSeeder.Plan plan = ExamBankSeeder.plan(List.of(), Map.of(db.id(), db), Map.of(), NOW);
        assertThat(plan.delete()).containsExactly(A.id());
        assertThat(plan.journal()).singleElement().satisfies(r -> {
            assertThat(r.origin()).isEqualTo(ExamQuestionRevision.Origin.DATABASE);
            assertThat(r.content()).isEqualTo(db);
            assertThat(r.recordedAt()).isEqualTo(NOW);
        });
    }

    @Test
    void theMergeFallsBackToTheFileWhenTheMergedQuestionWouldBeInvalid() {
        ExamQuestion base = choice("Prompt?", "Explanation.", "a");
        ExamQuestion db = new ExamQuestion(base.id(), "c", "q", 0, base.type(), "Prompt?",
                List.of(new ExamDefinition.Option("a", "Alpha"), new ExamDefinition.Option("z", "Zeta")), "a",
                List.of(), "Explanation.", null, List.of(), base.sourceSha256());
        ExamQuestion file = choice("Prompt?", "Explanation.", "b"); // b n'existe plus dans les options de la base
        ExamQuestionMerge.Result result = ExamQuestionMerge.merge(base, db, file);
        assertThat(result.merged()).isEqualTo(file);
        assertThat(result.conflicts()).containsExactly("options");
        assertThat(ExamQuestionMerge.changedFields(base, db)).containsExactly("options");
    }

    /** Story #114 : une question livrée retirée en ligne ne revient pas au redémarrage, même fichier inchangé. */
    @Test
    void aDeliveredQuestionRemovedOnlineIsNotInsertedAgain() {
        Instant now = Instant.parse("2026-12-06T10:00:00Z");
        ExamBankSeeder.Plan plan = ExamBankSeeder.plan(List.of(A, B), Map.of(B.id(), B), Map.of(),
                Map.of(A.id(), A.sourceSha256()), now);
        assertThat(plan.write()).isEmpty();
        assertThat(plan.delete()).isEmpty();
        assertThat(plan.keptRemovals()).containsExactly(A.id());
        assertThat(plan.changedRemovals()).isEmpty();

        // le fichier en apporte une nouvelle version : signalée, toujours pas réinsérée
        ExamQuestion newer = ExamQuestion.of("c", 0, ExamDefinition.Question.trueFalse("a", "Statement a, revised.",
                true, "Because a."));
        plan = ExamBankSeeder.plan(List.of(newer, B), Map.of(B.id(), B), Map.of(),
                Map.of(A.id(), A.sourceSha256()), now);
        assertThat(plan.write()).isEmpty();
        assertThat(plan.changedRemovals()).containsExactly(A.id());

        // sans trace (avant la story) : réinsérée, comme toute question nouvelle
        assertThat(ExamBankSeeder.plan(List.of(A, B), Map.of(B.id(), B)).write()).containsExactly(A);
    }

    // --- Story #115 : reprise COMPLÈTE de l'examen d'un cours ---

    @Test
    void goingBackToTheFileRestoresExactlyTheDeliveredBankAndJournalsWhatItReplaces() {
        ExamQuestion editedB = edited(B);
        ExamQuestion authored = ExamQuestion.of("c", 2, ExamDefinition.Question.trueFalse("online",
                "Statement written online.", true, "Because.")).withSource(null);
        // A retirée en ligne, B modifiée en base, une question saisie en ligne
        ExamBankSeeder.Revert revert = ExamBankSeeder.revertPlan(List.of(A, B), List.of(editedB, authored), Map.of(),
                NOW);
        assertThat(revert.write()).containsExactly(A, B);
        assertThat(revert.delete()).containsExactly(authored.id());
        assertThat(revert.journal()).extracting(ExamQuestionRevision::fingerprint)
                .contains(editedB.fingerprint(), authored.fingerprint(), A.fingerprint(), B.fingerprint());
        assertThat(revert.journal()).filteredOn(r -> r.fingerprint().equals(editedB.fingerprint()))
                .extracting(ExamQuestionRevision::origin).containsExactly(ExamQuestionRevision.Origin.DATABASE);
        assertThat(revert.changed()).isTrue();

        // déjà conforme au fichier : rien à écrire ; versions déjà au journal non réinscrites
        ExamBankSeeder.Revert nothing = ExamBankSeeder.revertPlan(List.of(A, B), List.of(A, B), Map.of(), NOW);
        assertThat(nothing.changed()).isFalse();
        assertThat(nothing.journal()).isEmpty();
        Map<String, ExamQuestionRevision> journaled = Map.of(
                ExamQuestionRevision.idOf(editedB.id(), editedB.fingerprint()),
                ExamQuestionRevision.of(editedB, ExamQuestionRevision.Origin.DATABASE, NOW));
        assertThat(ExamBankSeeder.revertPlan(List.of(B), List.of(editedB), journaled, NOW).journal())
                .extracting(ExamQuestionRevision::fingerprint).containsExactly(B.fingerprint());
        // même contenu à un autre rang : remis au rang du fichier
        ExamQuestion moved = new ExamQuestion(B.id(), B.courseId(), B.questionId(), 5, B.type(), B.prompt(),
                B.options(), B.correctOptionId(), B.acceptedAnswers(), B.explanation(), B.section(), B.formerIds(),
                B.sourceSha256());
        assertThat(ExamBankSeeder.revertPlan(List.of(B), List.of(moved), Map.of(), NOW).write()).containsExactly(B);
    }
}
