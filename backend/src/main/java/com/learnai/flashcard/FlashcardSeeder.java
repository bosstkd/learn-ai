package com.learnai.flashcard;

import com.learnai.exam.ExamBank;
import com.learnai.exam.ExamDefinition;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * Écrit au démarrage les flashcards de chaque cours dans {@code flashcards} : une carte par question de la banque
 * de son examen EN BASE ({@link ExamBank}, story #99 : après {@code ExamBankSeeder}, une question modifiée en base
 * modifie sa carte), puis les cartes rédigées du cours ({@link AuthoredFlashcards}). Idempotent :
 * seules les cartes nouvelles, modifiées ou remises en service sont écrites. Story #98 :
 * <ul>
 *   <li>carte RENOMMÉE ({@link FlashcardRenames} : ancien identifiant déclaré dans {@code formerIds} de la
 *   question, ou même recto dans le même cours) : les états de révision de l'ancienne carte sont transférés à la
 *   nouvelle AVANT son écriture ({@link #moveStates}) : l'historique de l'apprenant est conservé ;</li>
 *   <li>carte disparue du catalogue : RETIRÉE ({@code retiredAt}), jamais supprimée tout de suite : une instance
 *   plus ancienne qui redémarre pendant un déploiement progressif retire les cartes qu'elle ne connaît pas sans
 *   rien effacer ; la version suivante les remet en service, états intacts ;</li>
 *   <li>purge CIBLÉE : seules les cartes retirées depuis plus de {@code app.flashcards.retired-retention} sont
 *   supprimées, avec leurs états (requête sur l'index {@code ix_flashcard_review_states_card}) ; plus de
 *   parcours de toute la collection des états.</li>
 * </ul>
 */
@Component
@Order(7)
public class FlashcardSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(FlashcardSeeder.class);

    private final ExamBank exams;
    private final AuthoredFlashcards authored;
    private final FlashcardRepository repository;
    private final MongoTemplate mongo;
    private final Clock clock;
    private final Duration retiredRetention;

    @Autowired
    public FlashcardSeeder(ExamBank exams, AuthoredFlashcards authored, FlashcardRepository repository,
                           MongoTemplate mongo, Clock clock,
                           @Value("${app.flashcards.retired-retention:P30D}") Duration retiredRetention) {
        if (retiredRetention.isNegative()) {
            throw new IllegalArgumentException("app.flashcards.retired-retention (FLASHCARDS_RETIRED_RETENTION) "
                    + "must not be negative.");
        }
        this.exams = exams;
        this.authored = authored;
        this.repository = repository;
        this.mongo = mongo;
        this.clock = clock;
        this.retiredRetention = retiredRetention;
    }

    @Override
    public void run(ApplicationArguments args) {
        load();
    }

    /** Synchronise la collection avec le catalogue ; renvoie le nombre de cartes écrites ou retirées. */
    public int load() {
        List<ExamDefinition> catalog = exams.all().values().stream()
                .sorted(Comparator.comparing(ExamDefinition::courseId)).toList();
        List<Flashcard> wanted = catalog.stream()
                .flatMap(exam -> {
                    List<Flashcard> cards = new ArrayList<>(cardsOf(exam));
                    cards.addAll(authored.cardsOf(exam.courseId(), cards.size()));
                    return cards.stream();
                }).toList();
        Map<String, List<String>> declared = new HashMap<>();
        catalog.forEach(exam -> declared.putAll(declaredFormerIds(exam)));
        Map<String, Flashcard> existing = new HashMap<>();
        repository.findAll().forEach(c -> existing.put(c.id(), c));
        Instant now = clock.instant();

        Map<String, String> renames = FlashcardRenames.detect(wanted, existing.values(), declared);
        long moved = 0;
        for (Map.Entry<String, String> rename : renames.entrySet()) {
            moved += moveStates(rename.getValue(), rename.getKey());
        }
        List<Flashcard> changed = wanted.stream().filter(c -> !c.equals(existing.get(c.id()))).toList();
        if (!changed.isEmpty()) {
            repository.saveAll(changed);
        }
        Set<String> wantedIds = wanted.stream().map(Flashcard::id).collect(Collectors.toSet());
        List<String> retired = existing.values().stream()
                .filter(c -> c.active() && !wantedIds.contains(c.id())).map(Flashcard::id).toList();
        if (!retired.isEmpty()) {
            mongo.updateMulti(Query.query(Criteria.where("_id").in(retired).and("retiredAt").is(null)),
                    Update.update("retiredAt", now), Flashcard.class);
        }
        int purged = purgeRetired(now.minus(retiredRetention), wantedIds);
        log.info("Flashcards: {} cards, {} written, {} retired, {} renamed ({} review state(s) moved), "
                        + "{} retired card(s) purged", wanted.size(), changed.size(), retired.size(), renames.size(),
                moved, purged);
        return changed.size() + retired.size();
    }

    /** Anciens identifiants DE CARTE déclarés par les questions d'un examen ({@code formerIds}, pur). */
    static Map<String, List<String>> declaredFormerIds(ExamDefinition exam) {
        Map<String, List<String>> declared = new HashMap<>();
        for (ExamDefinition.Question q : exam.questions()) {
            if (!q.formerIds().isEmpty()) {
                declared.put(Flashcard.idOf(exam.courseId(), q.id()),
                        q.formerIds().stream().map(old -> Flashcard.idOf(exam.courseId(), old)).toList());
            }
        }
        return declared;
    }

    /**
     * Transfère les états de révision de la carte {@code fromCardId} à {@code toCardId} (lecture indexée par
     * {@code cardId}) : copie sous la nouvelle clé (un état déjà présent pour la nouvelle carte est gardé) puis
     * suppression de l'ancien. Idempotent. Renvoie le nombre d'états transférés.
     */
    long moveStates(String fromCardId, String toCardId) {
        List<ReviewState> states = mongo.find(Query.query(Criteria.where("cardId").is(fromCardId)),
                ReviewState.class);
        long moved = 0;
        for (ReviewState s : states) {
            ReviewState copy = new ReviewState(ReviewState.key(s.userId(), toCardId), s.userId(), toCardId,
                    s.courseId(), s.repetitions(), s.intervalDays(), s.easeFactor(), s.dueAt(), s.lastReviewedAt(),
                    s.lastRating(), s.reviews(), s.introducedAt(), s.repeatUntil());
            try {
                mongo.insert(copy);
                moved++;
            } catch (DuplicateKeyException e) {
                // l'apprenant a déjà révisé la nouvelle carte : son état le plus récent est gardé
            }
            mongo.remove(Query.query(Criteria.where("_id").is(s.id())), ReviewState.class);
        }
        return moved;
    }

    /**
     * Supprime les cartes retirées avant {@code cutoff} (suppression conditionnelle : une carte remise en service
     * entre-temps est gardée) puis les états de révision qui les visent. Renvoie le nombre de cartes supprimées.
     */
    int purgeRetired(Instant cutoff, Set<String> wantedIds) {
        List<Flashcard> expired = mongo.find(Query.query(Criteria.where("retiredAt").lte(cutoff)), Flashcard.class);
        int purged = 0;
        for (Flashcard card : expired) {
            if (wantedIds.contains(card.id())) {
                continue; // remise en service par ce chargement
            }
            long deleted = mongo.remove(Query.query(Criteria.where("_id").is(card.id()).and("retiredAt")
                    .lte(cutoff)), Flashcard.class).getDeletedCount();
            if (deleted == 1) {
                mongo.remove(Query.query(Criteria.where("cardId").is(card.id())), ReviewState.class);
                purged++;
            }
        }
        return purged;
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
