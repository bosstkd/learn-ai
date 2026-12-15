package com.learnai.exercise;

import com.learnai.error.ErrorCode;
import com.learnai.error.FieldErrors;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Story #249 : règles PURES de saisie des tests cachés d'un exercice. Champs en erreur :
 * {@code hiddenTests} (liste), {@code hiddenTests[i].name|labelEn|labelFr|code}. Un test : nom technique obligatoire
 * (identifiant Python minuscule, unique dans l'exercice, sans tenir compte de la casse), libellé anglais obligatoire
 * (français facultatif : repli sur l'anglais), code obligatoire, unique, qui définit une fonction {@code test_…} et
 * utilise {@code assert}.
 */
public final class HiddenTestRules {

    public static final int MAX_HIDDEN_TESTS = 30;
    public static final int MAX_NAME_LENGTH = 80;
    public static final int MAX_LABEL_LENGTH = 200;
    public static final int MAX_CODE_LENGTH = CodeExercise.MAX_CODE_LENGTH;

    private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9_]*");
    private static final Pattern TEST_FUNCTION = Pattern.compile("(?m)^def\\s+test_\\w*\\s*\\(");
    private static final Pattern ASSERT = Pattern.compile("(?m)^\\s*assert\\b");

    private HiddenTestRules() {
    }

    /** Erreurs par champ de la liste saisie (vide = valide). */
    public static FieldErrors problems(List<CodeExercise.HiddenTest> tests) {
        FieldErrors errors = new FieldErrors();
        if (tests == null) {
            return errors;
        }
        if (tests.size() > MAX_HIDDEN_TESTS) {
            errors.put("hiddenTests", ErrorCode.EXERCISE_HIDDEN_TESTS_TOO_MANY, Map.of("max", MAX_HIDDEN_TESTS));
        }
        Map<String, Integer> names = new HashMap<>();
        Map<String, Integer> codes = new HashMap<>();
        for (int i = 0; i < tests.size(); i++) {
            String field = "hiddenTests[" + i + "].";
            CodeExercise.HiddenTest test = tests.get(i);
            String name = test == null ? null : trimmed(test.name());
            String en = test == null || test.label() == null ? null : trimmed(test.label().en());
            String fr = test == null || test.label() == null ? null : trimmed(test.label().fr());
            String code = test == null ? null : test.code();
            if (name == null) {
                errors.put(field + "name", ErrorCode.EXERCISE_HIDDEN_TEST_NAME_REQUIRED);
            } else if (name.length() > MAX_NAME_LENGTH || !NAME.matcher(name).matches()) {
                errors.put(field + "name", ErrorCode.EXERCISE_HIDDEN_TEST_NAME_INVALID, Map.of("max", MAX_NAME_LENGTH));
            } else if (names.putIfAbsent(name.toLowerCase(), i) != null) {
                errors.put(field + "name", ErrorCode.EXERCISE_HIDDEN_TEST_NAME_DUPLICATE);
            }
            if (en == null) {
                errors.put(field + "labelEn", ErrorCode.EXERCISE_HIDDEN_TEST_LABEL_REQUIRED);
            } else if (en.length() > MAX_LABEL_LENGTH) {
                errors.put(field + "labelEn", ErrorCode.EXERCISE_HIDDEN_TEST_LABEL_TOO_LONG,
                        Map.of("max", MAX_LABEL_LENGTH));
            }
            if (fr != null && fr.length() > MAX_LABEL_LENGTH) {
                errors.put(field + "labelFr", ErrorCode.EXERCISE_HIDDEN_TEST_LABEL_TOO_LONG,
                        Map.of("max", MAX_LABEL_LENGTH));
            }
            if (code == null || code.isBlank()) {
                errors.put(field + "code", ErrorCode.EXERCISE_HIDDEN_TEST_CODE_REQUIRED);
            } else if (code.length() > MAX_CODE_LENGTH) {
                errors.put(field + "code", ErrorCode.EXERCISE_HIDDEN_TEST_CODE_TOO_LONG,
                        Map.of("max", MAX_CODE_LENGTH));
            } else if (!TEST_FUNCTION.matcher(code).find() || !ASSERT.matcher(code).find()) {
                errors.put(field + "code", ErrorCode.EXERCISE_HIDDEN_TEST_CODE_NOT_A_TEST);
            } else if (codes.putIfAbsent(normalizedCode(code), i) != null) {
                errors.put(field + "code", ErrorCode.EXERCISE_HIDDEN_TEST_CODE_DUPLICATE);
            }
        }
        return errors;
    }

    /** Test tel qu'il sera enregistré : nom et libellés sans espaces de bord, code sans espaces finaux de ligne. */
    public static CodeExercise.HiddenTest normalized(CodeExercise.HiddenTest test) {
        return new CodeExercise.HiddenTest(trimmed(test.name()),
                com.learnai.i18n.LocalizedText.of(test.label() == null ? null : trimmed(test.label().en()),
                        test.label() == null ? null : trimmed(test.label().fr())),
                test.code() == null ? null : normalizedCode(test.code()) + "\n");
    }

    private static String normalizedCode(String code) {
        return code.replace("\r\n", "\n").replaceAll("(?m)[ \\t]+$", "")
                .replaceFirst("\\A(?:[ \\t]*\n)+", "").stripTrailing();
    }

    private static String trimmed(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
