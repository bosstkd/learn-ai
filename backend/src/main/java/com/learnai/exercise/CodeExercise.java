package com.learnai.exercise;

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
 */
public record CodeExercise(String courseId, String id, LocalizedText title, LocalizedText prompt, String starterCode,
                           String solution, List<Test> tests) {

    /** Longueur maximale du code de l'apprenant (et du code d'un test), comme le bac à sable. */
    public static final int MAX_CODE_LENGTH = 20000;
    public static final int MIN_TESTS = 1;
    public static final int MAX_TESTS = 20;
    public static final int MAX_TEST_NAME_LENGTH = 120;
    private static final Pattern SLUG = Pattern.compile("[a-z0-9]+(-[a-z0-9]+)*");

    /** Test d'un exercice : nom montré à l'apprenant, code Python (assertions) gardé sur le serveur. */
    public record Test(String name, String code) {
    }

    public CodeExercise {
        tests = tests == null ? List.of() : List.copyOf(tests);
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
