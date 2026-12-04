package com.learnai.exam;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Story #102 : versions modifiées en base à inscrire au journal (calcul pur du passage planifié). */
class ExamQuestionJournalTest {

    private static final Instant NOW = Instant.parse("2026-12-04T10:00:00Z");
    private static final ExamQuestion FILE = ExamQuestion.of("c", 0, ExamDefinition.Question.trueFalse("a",
            "Statement a.", true, "Because a."));

    private static ExamQuestion withExplanation(ExamQuestion q, String explanation) {
        return new ExamQuestion(q.id(), q.courseId(), q.questionId(), q.position(), q.type(), q.prompt(), q.options(),
                q.correctOptionId(), q.acceptedAnswers(), explanation, q.section(), q.formerIds(), q.sourceSha256());
    }

    @Test
    void onlyDatabaseVersionsMissingFromTheJournalAreRecorded() {
        ExamQuestion edited = withExplanation(FILE, "Edited.");
        ExamQuestion authored = withExplanation(FILE, "Authored.").withSource(null);
        List<ExamQuestionRevision> untraced = ExamQuestionJournal.untraced(List.of(FILE, edited), Set.of(), NOW);
        assertThat(untraced).singleElement().satisfies(r -> {
            assertThat(r.content()).isEqualTo(edited);
            assertThat(r.origin()).isEqualTo(ExamQuestionRevision.Origin.DATABASE);
            assertThat(r.recordedAt()).isEqualTo(NOW);
        });
        assertThat(ExamQuestionJournal.untraced(List.of(edited),
                Set.of(ExamQuestionRevision.idOf(edited.id(), edited.fingerprint())), NOW)).isEmpty();
        assertThat(ExamQuestionJournal.untraced(List.of(authored), Set.of(), NOW)).hasSize(1);
    }

    @Test
    void theOriginOfAVersionTellsAFileImportFromADatabaseEdit() {
        assertThat(ExamQuestionJournal.originOf(FILE)).isEqualTo(ExamQuestionRevision.Origin.FILE);
        assertThat(ExamQuestionJournal.originOf(withExplanation(FILE, "x")))
                .isEqualTo(ExamQuestionRevision.Origin.DATABASE);
        assertThat(ExamQuestionJournal.originOf(FILE.withSource(null)))
                .isEqualTo(ExamQuestionRevision.Origin.DATABASE);
    }
}
