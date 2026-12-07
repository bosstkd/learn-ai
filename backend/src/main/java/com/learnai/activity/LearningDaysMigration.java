package com.learnai.activity;

import com.learnai.activity.LearningDaysRebuild.Source;
import com.learnai.migration.DataMigration;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Story #29 : reconstitue {@code learning_days} à partir des traces datées déjà en base, pour que la série de jours
 * des apprenants existants ne reparte pas de zéro : tentatives d'examen ({@code attemptedAt}), réponses et quiz
 * passés de rappel ({@code answeredAt}, {@code skippedAt}), états de flashcards ({@code introducedAt},
 * {@code lastReviewedAt}), dernière section ouverte ({@code course_progress.lastSectionAt}) et dernière lecture
 * ({@code course_section_reads.updatedAt}). Complétée par la migration 013 ({@link LearningDaysMoreSourcesMigration},
 * story #113). Logique commune : {@link LearningDaysRebuild} (idempotente).
 */
@Component
public class LearningDaysMigration implements DataMigration {

    public static final String ID = "012-learning-days";

    static final List<Source> SOURCES = List.of(
            new Source("exam_attempts", "attemptedAt", ActivityKind.EXAM_ATTEMPT),
            new Source("section_recall_answers", "answeredAt", ActivityKind.RECALL_ANSWER),
            new Source("section_recall_skips", "skippedAt", ActivityKind.RECALL_SKIP),
            new Source("flashcard_review_states", "introducedAt", ActivityKind.FLASHCARD_REVIEW),
            new Source("flashcard_review_states", "lastReviewedAt", ActivityKind.FLASHCARD_REVIEW),
            new Source("course_progress", "lastSectionAt", ActivityKind.SECTION_READ),
            new Source("course_section_reads", "updatedAt", ActivityKind.SECTION_READ));

    private final LearningDaysRebuild rebuild;

    public LearningDaysMigration(LearningDaysRebuild rebuild) {
        this.rebuild = rebuild;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public int migrate() {
        return rebuild.rebuild(SOURCES, null);
    }
}
