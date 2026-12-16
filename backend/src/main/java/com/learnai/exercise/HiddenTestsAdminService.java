package com.learnai.exercise;

import com.learnai.error.ErrorCode;
import com.learnai.error.FieldErrors;
import com.learnai.i18n.LocalizedText;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Story #249 (ADMIN) : lecture et écriture des tests CACHÉS des exercices de code. Liste ENTIÈRE remplacée à chaque
 * enregistrement (ajout, modification, ordre, suppression), validée par {@link HiddenTestRules}, protégée par
 * l'empreinte lue ({@link ExerciseHiddenTests#fingerprint}) : modifiée entre-temps => 409.
 */
@Service
public class HiddenTestsAdminService {

    private final CodeExerciseCatalog catalog;
    private final ExerciseHiddenTestsStore store;
    private final ExerciseHiddenTestsRepository repository;
    private final Clock clock;

    public HiddenTestsAdminService(CodeExerciseCatalog catalog, ExerciseHiddenTestsStore store,
                                   ExerciseHiddenTestsRepository repository, Clock clock) {
        this.catalog = catalog;
        this.store = store;
        this.repository = repository;
        this.clock = clock;
    }

    /** Test caché vu par l'administrateur (format de saisie). */
    public record AdminHiddenTest(String name, String labelEn, String labelFr, String code) {

        static AdminHiddenTest of(CodeExercise.HiddenTest test) {
            return new AdminHiddenTest(test.name(), LocalizedText.englishOf(test.label()),
                    test.label() == null ? null : test.label().fr(), test.code());
        }

        CodeExercise.HiddenTest toHiddenTest() {
            return new CodeExercise.HiddenTest(name, LocalizedText.of(labelEn, labelFr), code);
        }
    }

    /** Exercice et ses tests cachés ; {@code tests} = noms des tests VISIBLES (rappel, lecture seule). */
    public record HiddenTestsView(String courseId, String exerciseId, String title, List<String> tests,
                                  List<AdminHiddenTest> hiddenTests, String fingerprint, int maxHiddenTests,
                                  int maxCodeLength, Instant updatedAt, String updatedBy) {
    }

    /** Ligne de la liste des exercices (administration). */
    public record ExerciseItem(String courseId, String exerciseId, String title, int hiddenTests) {
    }

    /** Enregistrement : empreinte lue + liste complète, dans l'ordre voulu. */
    public record HiddenTestsRequest(String fingerprint, List<AdminHiddenTest> hiddenTests) {
    }

    public List<ExerciseItem> list() {
        List<ExerciseItem> items = new ArrayList<>();
        for (CodeExercise exercise : catalog.all()) {
            items.add(new ExerciseItem(exercise.courseId(), exercise.id(), LocalizedText.englishOf(exercise.title()),
                    store.hiddenTestsOf(exercise).size()));
        }
        return items;
    }

    public HiddenTestsView get(String courseId) {
        return view(require(courseId));
    }

    public HiddenTestsView save(String adminEmail, String courseId, HiddenTestsRequest request) {
        CodeExercise exercise = require(courseId);
        List<CodeExercise.HiddenTest> current = store.hiddenTestsOf(exercise);
        if (request == null || request.hiddenTests() == null) {
            throw new HiddenTestsAdminException(400, ErrorCode.EXERCISE_HIDDEN_TESTS_INVALID,
                    FieldErrors.of("hiddenTests", ErrorCode.FIELD_REQUIRED));
        }
        if (request.fingerprint() == null
                || !request.fingerprint().equals(ExerciseHiddenTests.fingerprint(exercise.id(), current))) {
            throw new HiddenTestsAdminException(409, ErrorCode.EXERCISE_HIDDEN_TESTS_STALE, FieldErrors.none());
        }
        List<CodeExercise.HiddenTest> wanted = request.hiddenTests().stream()
                .map(t -> t == null ? new CodeExercise.HiddenTest(null, null, null) : t.toHiddenTest()).toList();
        FieldErrors errors = HiddenTestRules.problems(wanted);
        if (!errors.isEmpty()) {
            throw new HiddenTestsAdminException(400, ErrorCode.EXERCISE_HIDDEN_TESTS_INVALID, errors);
        }
        repository.save(new ExerciseHiddenTests(courseId, exercise.id(),
                wanted.stream().map(HiddenTestRules::normalized).toList(), clock.instant(), adminEmail));
        return get(courseId);
    }

    private HiddenTestsView view(CodeExercise exercise) {
        ExerciseHiddenTests stored = repository.findById(exercise.courseId())
                .filter(doc -> exercise.id().equals(doc.exerciseId())).orElse(null);
        List<CodeExercise.HiddenTest> hidden = stored == null ? List.of() : stored.hiddenTests();
        return new HiddenTestsView(exercise.courseId(), exercise.id(), LocalizedText.englishOf(exercise.title()),
                exercise.tests().stream().map(CodeExercise.Test::name).toList(),
                hidden.stream().map(AdminHiddenTest::of).toList(),
                ExerciseHiddenTests.fingerprint(exercise.id(), hidden), HiddenTestRules.MAX_HIDDEN_TESTS,
                HiddenTestRules.MAX_CODE_LENGTH, stored == null ? null : stored.updatedAt(),
                stored == null ? null : stored.updatedBy());
    }

    private CodeExercise require(String courseId) {
        return catalog.find(courseId).orElseThrow(CodeExerciseNotFoundException::new);
    }
}
