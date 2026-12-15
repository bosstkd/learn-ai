package com.learnai.exercise;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnai.error.FieldErrors;
import com.learnai.i18n.LocalizedText;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Story #249 : règles pures de saisie des tests cachés. */
class HiddenTestRulesTest {

    private static CodeExercise.HiddenTest test(String name, String en, String fr, String code) {
        return new CodeExercise.HiddenTest(name, LocalizedText.of(en, fr), code);
    }

    private static String code(String fn) {
        return "def " + fn + "():\n    assert 1 + 1 == 2\n";
    }

    @Test
    void aValidListHasNoProblemAndAnEmptyListIsValid() {
        assertThat(HiddenTestRules.problems(List.of()).isEmpty()).isTrue();
        assertThat(HiddenTestRules.problems(List.of(test("empty_text", "Empty text", null, code("test_empty")),
                test("one_word", "One word", "Un mot", code("test_one_word")))).isEmpty()).isTrue();
    }

    @Test
    void aTestWithoutNameLabelOrCodeIsRefusedFieldByField() {
        FieldErrors errors = HiddenTestRules.problems(List.of(test(" ", null, null, "  ")));
        assertThat(errors.codes()).containsEntry("hiddenTests[0].name", "EXERCISE_HIDDEN_TEST_NAME_REQUIRED")
                .containsEntry("hiddenTests[0].labelEn", "EXERCISE_HIDDEN_TEST_LABEL_REQUIRED")
                .containsEntry("hiddenTests[0].code", "EXERCISE_HIDDEN_TEST_CODE_REQUIRED");
        assertThat(HiddenTestRules.problems(Collections.singletonList(null)).codes())
                .containsKey("hiddenTests[0].name");
    }

    @Test
    void duplicatesAreRefusedOnTheSecondTest() {
        FieldErrors errors = HiddenTestRules.problems(List.of(test("same", "A", null, code("test_a")),
                test("Same", "B", null, "def test_a():\n    assert 1 + 1 == 2   \n\n")));
        assertThat(errors.codes()).containsOnlyKeys("hiddenTests[1].name", "hiddenTests[1].code");
        assertThat(errors.codes().get("hiddenTests[1].name")).isEqualTo("EXERCISE_HIDDEN_TEST_NAME_INVALID");
        errors = HiddenTestRules.problems(List.of(test("same", "A", null, code("test_a")),
                test("same", "B", null, code("test_b"))));
        assertThat(errors.codes()).containsExactlyEntriesOf(
                java.util.Map.of("hiddenTests[1].name", "EXERCISE_HIDDEN_TEST_NAME_DUPLICATE"));
        errors = HiddenTestRules.problems(List.of(test("a", "A", null, code("test_a")),
                test("b", "B", null, "def test_a():\n    assert 1 + 1 == 2   \n\n")));
        assertThat(errors.codes()).containsExactlyEntriesOf(
                java.util.Map.of("hiddenTests[1].code", "EXERCISE_HIDDEN_TEST_CODE_DUPLICATE"));
    }

    @Test
    void theCodeMustDefineATestFunctionWithAssert() {
        assertThat(HiddenTestRules.problems(List.of(test("a", "A", null, "assert True\n"))).codes())
                .containsEntry("hiddenTests[0].code", "EXERCISE_HIDDEN_TEST_CODE_NOT_A_TEST");
        assertThat(HiddenTestRules.problems(List.of(test("a", "A", null, "def test_a():\n    return 1\n"))).codes())
                .containsEntry("hiddenTests[0].code", "EXERCISE_HIDDEN_TEST_CODE_NOT_A_TEST");
        assertThat(HiddenTestRules.problems(List.of(test("a", "A", null, "def check():\n    assert 1\n"))).codes())
                .containsEntry("hiddenTests[0].code", "EXERCISE_HIDDEN_TEST_CODE_NOT_A_TEST");
    }

    @Test
    void limitsAreEnforced() {
        List<CodeExercise.HiddenTest> many = new ArrayList<>();
        for (int i = 0; i <= HiddenTestRules.MAX_HIDDEN_TESTS; i++) {
            many.add(test("t" + i, "T", null, code("test_" + i)));
        }
        assertThat(HiddenTestRules.problems(many).codes()).containsEntry("hiddenTests",
                "EXERCISE_HIDDEN_TESTS_TOO_MANY");
        assertThat(HiddenTestRules.problems(List.of(test("x".repeat(81), "A", "f".repeat(201), code("test_a"))))
                .codes()).containsEntry("hiddenTests[0].name", "EXERCISE_HIDDEN_TEST_NAME_INVALID")
                .containsEntry("hiddenTests[0].labelFr", "EXERCISE_HIDDEN_TEST_LABEL_TOO_LONG");
    }

    @Test
    void savedTestsAreTrimmedAndTheCodeKeepsItsIndentation() {
        CodeExercise.HiddenTest saved = HiddenTestRules.normalized(
                test(" a ", " Label ", "  ", "\n\ndef test_a():  \r\n    assert True\n\n"));
        assertThat(saved.name()).isEqualTo("a");
        assertThat(saved.label()).isEqualTo(new LocalizedText("Label", null));
        assertThat(saved.code()).isEqualTo("def test_a():\n    assert True\n");
    }

    @Test
    void theFingerprintChangesWithOrderAndLabels() {
        List<CodeExercise.HiddenTest> one = List.of(test("a", "A", null, code("test_a")),
                test("b", "B", null, code("test_b")));
        String fp = ExerciseHiddenTests.fingerprint("ex", one);
        assertThat(fp).hasSize(64).isEqualTo(ExerciseHiddenTests.fingerprint("ex", List.copyOf(one)));
        assertThat(ExerciseHiddenTests.fingerprint("ex", List.of(one.get(1), one.get(0)))).isNotEqualTo(fp);
        assertThat(ExerciseHiddenTests.fingerprint("ex", List.of(test("a", "A", "Fr", code("test_a")), one.get(1))))
                .isNotEqualTo(fp);
    }
}
