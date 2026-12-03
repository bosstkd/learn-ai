package com.learnai.flashcard;

import com.learnai.exam.ExamCatalog;
import com.learnai.exam.ExamDefinition;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Écrit au démarrage les flashcards de chaque cours dans {@code flashcards}, à partir de la banque de questions de
 * son examen ({@link ExamCatalog}) : une carte par question. Idempotent : seules les cartes nouvelles ou modifiées
 * sont écrites, celles dont la question a disparu sont supprimées (leurs états de révision ne sont plus lus).
 */
@Component
@Order(6)
public class FlashcardSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(FlashcardSeeder.class);

    private final ExamCatalog exams;
    private final FlashcardRepository repository;

    public FlashcardSeeder(ExamCatalog exams, FlashcardRepository repository) {
        this.exams = exams;
        this.repository = repository;
    }

    @Override
    public void run(ApplicationArguments args) {
        load();
    }

    /** Synchronise la collection avec les examens ; renvoie le nombre de cartes écrites ou supprimées. */
    public int load() {
        List<Flashcard> wanted = exams.all().values().stream()
                .sorted(Comparator.comparing(ExamDefinition::courseId))
                .flatMap(exam -> cardsOf(exam).stream()).toList();
        Map<String, Flashcard> existing = new HashMap<>();
        repository.findAll().forEach(c -> existing.put(c.id(), c));
        List<Flashcard> changed = wanted.stream().filter(c -> !c.equals(existing.get(c.id()))).toList();
        Set<String> wantedIds = wanted.stream().map(Flashcard::id).collect(Collectors.toSet());
        List<String> removed = existing.keySet().stream().filter(id -> !wantedIds.contains(id)).toList();
        if (!changed.isEmpty()) {
            repository.saveAll(changed);
        }
        if (!removed.isEmpty()) {
            repository.deleteAllById(removed);
        }
        log.info("Flashcards: {} cards, {} written, {} removed", wanted.size(), changed.size(), removed.size());
        return changed.size() + removed.size();
    }

    /**
     * Cartes d'un examen (calcul pur) : recto = énoncé, verso = libellé de la bonne option ou première réponse
     * acceptée, explication = celle de la question.
     */
    public static List<Flashcard> cardsOf(ExamDefinition exam) {
        List<Flashcard> cards = new ArrayList<>();
        int position = 0;
        for (ExamDefinition.Question q : exam.questions()) {
            String back = q.isShortAnswer() ? q.acceptedAnswers().get(0)
                    : q.options().stream().filter(o -> o.id().equals(q.correctOptionId()))
                            .map(ExamDefinition.Option::label).findFirst().orElseThrow();
            cards.add(new Flashcard(Flashcard.idOf(exam.courseId(), q.id()), exam.courseId(), q.id(), position++,
                    q.prompt(), back, q.explanation()));
        }
        return cards;
    }
}
