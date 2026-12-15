package com.learnai.exercise;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.learnai.i18n.LocalizedText;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Exercice de code noté d'un examen (story #61), lu dans {@code resources/exercises/<courseId>.json} :
 * {@code {courseId, id, title, prompt, fr: {title, prompt}?, starterCode, solution, tests: [{name, code}]}}.
 * Titre et énoncé en anglais (variante française facultative) ; la {@code solution} de référence n'est JAMAIS servie
 * (elle sert aux tests : tous ses tests passent, ceux du code de départ non) ; le CODE des tests reste sur le
 * serveur, seul leur nom est montré à l'apprenant.
 * <p>
 * Story #249 : {@code hiddenTests} = tests CACHÉS saisis par un administrateur (collection
 * {@code code_exercise_hidden_tests}, {@link ExerciseHiddenTests}) : nom technique, libellé bilingue, code Python
 * (fonction {@code test_…} à base d'assert, jamais traduit). {@link JsonIgnore} : jamais sérialisés ; aucune route
 * apprenant ne les expose (ni nom technique, ni code) ; seules les routes {@code /api/admin/exercises/**} les lisent.
 * Les fichiers livrés n'en ont pas (liste vide).
 */
public record CodeExercise(String courseId, String id, LocalizedText title, LocalizedText prompt, String starterCode,
                           String solution, List<Test> tests, @JsonIgnore List<HiddenTest> hiddenTests) {

    /** Longueur maximale du code de l'apprenant (et du code d'un test), comme le bac à sable. */
    public static final int MAX_CODE_LENGTH = 20000;
    public static final int MIN_TESTS = 1;
    public static final int MAX_TESTS = 20;
    public static final int MAX_TEST_NAME_LENGTH = 120;
    private static final Pattern SLUG = Pattern.compile("[a-z0-9]+(-[a-z0-9]+)*");

    /** Test d'un exercice : nom montré à l'apprenant, code Python (assertions) gardé sur le serveur. */
    public record Test(String name, String code) {
    }

    /**
     * Story #249 : test caché d'un exercice : nom technique (identifiant), libellé bilingue (anglais obligatoire,
     * français facultatif avec repli sur l'anglais), code Python NON traduit.
     */
    public record HiddenTest(String name, LocalizedText label, String code) {
    }

    public CodeExercise {
        tests = tests == null ? List.of() : List.copyOf(tests);
        hiddenTests = hiddenTests == null ? List.of() : List.copyOf(hiddenTests);
    }

    /** Exercice sans test caché (fichiers livrés, tests). */
    public CodeExercise(String courseId, String id, LocalizedText title, LocalizedText prompt, String starterCode,
                        String solution, List<Test> tests) {
        this(courseId, id, title, prompt, starterCode, solution, tests, List.of());
    }

    /** Même exercice avec ces tests cachés. */
    public CodeExercise withHiddenTests(List<HiddenTest> hidden) {
        return new CodeExercise(courseId, id, title, prompt, starterCode, solution, tests, hidden);
    }

    /** Problèmes de l'exercice (vide = valide), en anglais pour le journal de démarrage. Pur. */
    public List<String> problems() {
        List<String> problems = new java.util.ArrayList<>();
        if (courseId == null || !SLUG.matcher(courseId).matches()) {
            problems.add("courseId must be a slug");
        }
        if (id == null || !SLUG.matcher(id).matches()) {
            problems.add("id must be a slug");
        }
        if (title == null || blank(title.en())) {
            problems.add("title is required");
        }
        if (prompt == null || blank(prompt.en())) {
            problems.add("prompt is required");
        }
        checkCode(problems, "starterCode", starterCode);
        checkCode(problems, "solution", solution);
        if (tests.size() < MIN_TESTS || tests.size() > MAX_TESTS) {
            problems.add("an exercise has " + MIN_TESTS + " to " + MAX_TESTS + " tests");
        }
        Set<String> names = new HashSet<>();
        for (Test test : tests) {
            if (test == null || blank(test.name()) || test.name().length() > MAX_TEST_NAME_LENGTH) {
                problems.add("each test needs a name of at most " + MAX_TEST_NAME_LENGTH + " characters");
                continue;
            }
            if (!names.add(test.name().trim().toLowerCase())) {
                problems.add("duplicate test name: " + test.name());
            }
            checkCode(problems, "test " + test.name(), test.code());
        }
        return problems;
    }

    private static void checkCode(List<String> problems, String field, String code) {
        if (blank(code)) {
            problems.add(field + " is required");
        } else if (code.length() > MAX_CODE_LENGTH) {
            problems.add(field + " is longer than " + MAX_CODE_LENGTH + " characters");
        }
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
