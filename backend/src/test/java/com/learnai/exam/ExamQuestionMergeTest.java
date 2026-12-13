package com.learnai.exam;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.i18n.LocalizedList;
import com.learnai.i18n.LocalizedText;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Story #131 : fusion à trois voies LANGUE PAR LANGUE. Modifier une seule variante (en base) pendant que le fichier
 * change l'autre n'est ni un conflit ni un avertissement {@code overwrittenEdits} ; deux modifications différentes de
 * la MÊME variante restent un conflit.
 */
class ExamQuestionMergeTest {

    private static ExamQuestion question(String promptEn, String promptFr, String labelAFr, List<String> acceptedFr) {
        return new ExamQuestion("c:q", "c", "q", 0, ExamDefinition.QuestionType.CHOICE,
                LocalizedText.of(promptEn, promptFr),
                List.of(new ExamQuestion.Choice("a", LocalizedText.of("Alpha", labelAFr)),
                        new ExamQuestion.Choice("b", LocalizedText.of("Beta", null))),
                "a", new LocalizedList(List.of(), acceptedFr), LocalizedText.of("Because.", "Parce que."), 1,
                List.of(), "sha");
    }

    @Test
    void aFrenchEditInTheDatabaseAndAnEnglishEditInTheFileMergeCleanly() {
        ExamQuestion base = question("Prompt?", "Énoncé ?", "Alpha fr", null);
        ExamQuestion db = question("Prompt?", "Énoncé corrigé ?", "Alpha corrigé", null);
        ExamQuestion file = question("New prompt?", "Énoncé ?", "Alpha fr", null);

        ExamQuestionMerge.Result result = ExamQuestionMerge.merge(base, db, file);

        assertThat(result.conflicts()).isEmpty();
        assertThat(result.keptFromDatabase()).containsExactly("prompt", "options");
        assertThat(result.merged().promptText()).isEqualTo(LocalizedText.of("New prompt?", "Énoncé corrigé ?"));
        assertThat(result.merged().choices().get(0).label()).isEqualTo(LocalizedText.of("Alpha", "Alpha corrigé"));
    }

    @Test
    void anEnglishEditInTheDatabaseKeepsTheFrenchAddedByTheFile() {
        ExamQuestion base = question("Prompt?", null, null, null);
        ExamQuestion db = question("Prompt edited online?", null, null, null);
        ExamQuestion file = question("Prompt?", "Énoncé ?", "Alpha fr", List.of("alpha"));

        ExamQuestionMerge.Result result = ExamQuestionMerge.merge(base, db, file);

        assertThat(result.conflicts()).isEmpty();
        assertThat(result.merged().promptText()).isEqualTo(LocalizedText.of("Prompt edited online?", "Énoncé ?"));
        assertThat(result.merged().choices().get(0).label().fr()).isEqualTo("Alpha fr");
        assertThat(result.merged().acceptedAnswersText().fr()).containsExactly("alpha");
    }

    @Test
    void twoDifferentEditsOfTheSameVariantAreStillAConflict() {
        ExamQuestion base = question("Prompt?", "Énoncé ?", null, null);
        ExamQuestion db = question("Prompt?", "Énoncé A ?", null, null);
        ExamQuestion file = question("Prompt?", "Énoncé B ?", null, null);

        ExamQuestionMerge.Result result = ExamQuestionMerge.merge(base, db, file);

        assertThat(result.conflicts()).containsExactly("prompt");
        assertThat(result.merged().promptText().fr()).isEqualTo("Énoncé B ?");
    }

    @Test
    void choicesWithDifferentIdsAreMergedAsAWhole() {
        ExamQuestion base = question("Prompt?", null, null, null);
        ExamQuestion db = new ExamQuestion("c:q", "c", "q", 0, ExamDefinition.QuestionType.CHOICE,
                LocalizedText.of("Prompt?"), List.of(new ExamQuestion.Choice("a", LocalizedText.of("Alpha")),
                new ExamQuestion.Choice("z", LocalizedText.of("Zeta"))), "a", LocalizedList.empty(),
                LocalizedText.of("Because.", "Parce que."), 1, List.of(), "sha");
        ExamQuestion file = question("Prompt?", null, "Alpha fr", null);

        ExamQuestionMerge.Result result = ExamQuestionMerge.merge(base, db, file);

        assertThat(result.conflicts()).containsExactly("options");
    }
}
