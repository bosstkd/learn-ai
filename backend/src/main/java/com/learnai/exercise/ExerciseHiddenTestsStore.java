package com.learnai.exercise;

import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Story #249 : exercice livré COMPLÉTÉ de ses tests cachés (lus en base). Document absent (exercice antérieur à la
 * story, migration pas encore passée) ou écrit pour un AUTRE exercice du même cours => aucun test caché, sans erreur.
 * Réservé aux usages serveur et à l'administration : les vues apprenant ne lisent que {@link CodeExerciseCatalog}.
 */
@Component
public class ExerciseHiddenTestsStore {

    private final CodeExerciseCatalog catalog;
    private final ExerciseHiddenTestsRepository repository;

    public ExerciseHiddenTestsStore(CodeExerciseCatalog catalog, ExerciseHiddenTestsRepository repository) {
        this.catalog = catalog;
        this.repository = repository;
    }

    public Optional<CodeExercise> find(String courseId) {
        return catalog.find(courseId).map(exercise -> exercise.withHiddenTests(hiddenTestsOf(exercise)));
    }

    /** Tests cachés de cet exercice (vide si aucun document, ou document d'un autre exercice). */
    public List<CodeExercise.HiddenTest> hiddenTestsOf(CodeExercise exercise) {
        return repository.findById(exercise.courseId())
                .filter(doc -> exercise.id().equals(doc.exerciseId()))
                .map(ExerciseHiddenTests::hiddenTests).orElse(List.of());
    }
}
