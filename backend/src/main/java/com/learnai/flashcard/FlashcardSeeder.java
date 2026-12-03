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
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

/**
 * Écrit au démarrage les flashcards de chaque cours dans {@code flashcards} : une carte par question de la banque
 * de son examen ({@link ExamCatalog}), puis les cartes rédigées du cours ({@link AuthoredFlashcards}). Idempotent :
 * seules les cartes nouvelles ou modifiées sont écrites ; une carte disparue (question retirée ou renommée, carte
 * rédigée retirée) est supprimée AVEC les états de révision qui la visent ({@code flashcard_review_states}, aussi
 * ceux laissés par une version antérieure) : plus aucun état orphelin en base.
 */
@Component
@Order(6)
public class FlashcardSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(FlashcardSeeder.class);

    private final ExamCatalog exams;
    private final AuthoredFlashcards authored;
    private final FlashcardRepository repository;
    private final MongoTemplate mongo;

    public FlashcardSeeder(ExamCatalog exams, AuthoredFlashcards authored, FlashcardRepository repository,
                           MongoTemplate mongo) {
        this.exams = exams;
        this.authored = authored;
        this.repository = repository;
        this.mongo = mongo;
    }

    @Override
    public void run(ApplicationArguments args) {
        load();
    }

    /** Synchronise la collection avec les examens ; renvoie le nombre de cartes écrites ou supprimées. */
    public int load() {
        List<Flashcard> wanted = exams.all().values().stream()
                .sorted(Comparator.comparing(ExamDefinition::courseId))
                .flatMap(exam -> {
                    List<Flashcard> cards = new ArrayList<>(cardsOf(exam));
                    cards.addAll(authored.cardsOf(exam.courseId(), cards.size()));
                    return cards.stream();
                }).toList();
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
        long orphans = purgeOrphanStates(wantedIds);
        log.info("Flashcards: {} cards, {} written, {} removed, {} orphan review state(s) deleted", wanted.size(),
                changed.size(), removed.size(), orphans);
        return changed.size() + removed.size();
    }

    /** Supprime les états de révision dont la carte n'existe plus ({@code cardId} hors des cartes écrites). */
    long purgeOrphanStates(Set<String> cardIds) {
        Query orphan = Query.query(Criteria.where("cardId").nin(cardIds));
        return mongo.remove(orphan, ReviewState.class).getDeletedCount();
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
