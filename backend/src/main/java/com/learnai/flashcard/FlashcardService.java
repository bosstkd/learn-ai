package com.learnai.flashcard;

import com.learnai.roadmap.RoadmapResponse;
import com.learnai.roadmap.RoadmapService;
import com.learnai.roadmap.Status;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

/**
 * Révisions par répétition espacée (story #24). Le paquet d'un apprenant n'est pas stocké : il est DÉDUIT des cours
 * validés (par examen ou positionnement) de la roadmap — les cartes d'un cours y entrent dès qu'il est validé,
 * nouvelles donc dues tout de suite. Seul l'état SM-2 de chaque carte révisée est écrit
 * ({@code flashcard_review_states}, un document par apprenant+carte, écriture conditionnelle).
 */
@Service
public class FlashcardService {

    private final FlashcardRepository cards;
    private final ReviewStateRepository states;
    private final FlashcardRoadmapState deck;
    private final RoadmapService roadmaps;
    private final MongoTemplate mongo;
    private final Clock clock;
    private final ZoneId dayZone;

    public FlashcardService(FlashcardRepository cards, ReviewStateRepository states, FlashcardRoadmapState deck,
                            RoadmapService roadmaps, MongoTemplate mongo, Clock clock,
                            @Value("${app.flashcards.day-zone:UTC}") String dayZone) {
        this.cards = cards;
        this.states = states;
        this.deck = deck;
        this.roadmaps = roadmaps;
        this.mongo = mongo;
        this.clock = clock;
        this.dayZone = ZoneId.of(dayZone);
    }

    /** Session du jour : cartes dues des cours validés de la roadmap (défaut si absente) ; 4 requêtes. */
    public DueFlashcards due(String userId, String roadmapId) {
        String id = RoadmapService.roadmapIdOrDefault(roadmapId);
        RoadmapResponse roadmap = roadmaps.progressOf(userId, id);
        List<String> validated = RoadmapService.validatedCourseIds(roadmap);
        Map<String, String> titles = new HashMap<>();
        roadmap.steps().forEach(s -> s.courses().forEach(c -> titles.put(c.id(), c.title())));
        FlashcardDeck.Session session = deck.session(userId, validated);
        List<FlashcardDeck.DueCard> due = session.cards();
        List<DueFlashcards.CardView> views = due.stream()
                .map(d -> DueFlashcards.CardView.of(d, titles.get(d.card().courseId())))
                .toList();
        long fresh = due.stream().filter(d -> d.state() == null).count();
        return new DueFlashcards(id, views.size(), (int) fresh, validated.size(), views, session.newLater(),
                deck.newPerDay());
    }

    /**
     * Enregistre l'auto-évaluation d'une carte due et calcule sa prochaine échéance (SM-2).
     *
     * @throws InvalidRatingException note absente ou inconnue (400)
     * @throws FlashcardNotFoundException carte inconnue (404)
     * @throws FlashcardNotInDeckException cours de la carte non validé (403)
     * @throws FlashcardNotDueException carte pas encore due, révisée au même moment ailleurs, ou nouvelle carte
     *                                   alors que le plafond journalier de nouvelles cartes est atteint (409)
     */
    public ReviewOutcome review(String userId, String cardId, String ratingValue) {
        Rating rating = Rating.parse(ratingValue).orElseThrow(InvalidRatingException::new);
        Flashcard card = cards.findById(cardId).orElseThrow(FlashcardNotFoundException::new);
        RoadmapResponse roadmap = roadmaps.roadmapForCourse(userId, card.courseId());
        if (!RoadmapService.validatedCourseIds(roadmap).contains(card.courseId())) {
            throw new FlashcardNotInDeckException();
        }
        Instant now = clock.instant();
        String key = ReviewState.key(userId, cardId);
        ReviewState current = states.findById(key).orElse(null);
        if (current != null && !current.isDue(now)) {
            throw new FlashcardNotDueException(current.dueAt());
        }
        if (current == null && !deck.canIntroduceNewCard(userId)) {
            throw new FlashcardNotDueException(deck.nextDay());
        }
        Sm2.State next = Sm2.next(current == null ? Sm2.State.NEW : current.sm2(), rating);
        ReviewState updated = new ReviewState(key, userId, cardId, card.courseId(), next.repetitions(),
                next.intervalDays(), next.easeFactor(), Sm2.dueAt(now, next.intervalDays(), dayZone), now, rating,
                current == null ? 1 : current.reviews() + 1, current == null ? now : current.introducedAt());
        if (current == null) {
            try {
                mongo.insert(updated);
            } catch (DuplicateKeyException e) { // première révision simultanée : l'autre a gagné
                throw new FlashcardNotDueException(states.findById(key).map(ReviewState::dueAt).orElse(null));
            }
        } else {
            Query unchanged = Query.query(Criteria.where("_id").is(key).and("reviews").is(current.reviews()));
            if (mongo.findAndReplace(unchanged, updated) == null) {
                throw new FlashcardNotDueException(states.findById(key).map(ReviewState::dueAt).orElse(null));
            }
        }
        return new ReviewOutcome(cardId, rating, updated.repetitions(), updated.intervalDays(),
                updated.easeFactor(), updated.dueAt(), now);
    }

    /** Résultat d'une révision : nouvel état SM-2 et prochaine échéance. */
    public record ReviewOutcome(String cardId, Rating rating, int repetitions, int intervalDays, double easeFactor,
                                Instant dueAt, Instant reviewedAt) {
    }
}
