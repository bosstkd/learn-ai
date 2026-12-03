package com.learnai.flashcard;

import com.learnai.roadmap.LearnerFlashcards;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

/**
 * Cartes dues d'un apprenant (2 requêtes : cartes des cours ; états de l'apprenant pour ces cours OU introduits
 * aujourd'hui, en une seule requête) ; implémente {@link LearnerFlashcards} pour le tableau de bord. Plafond de
 * nouvelles cartes par jour ({@code app.flashcards.new-per-day}, toutes roadmaps confondues : cartes dont la
 * première révision date d'aujourd'hui, jour du fuseau {@code app.flashcards.day-zone}). Ne dépend pas de
 * {@code RoadmapService} (qui dépend d'elle).
 */
@Component
public class FlashcardRoadmapState implements LearnerFlashcards {

    private final FlashcardRepository cards;
    private final MongoTemplate mongo;
    private final Clock clock;
    private final ZoneId dayZone;
    private final int newPerDay;

    public FlashcardRoadmapState(FlashcardRepository cards, MongoTemplate mongo, Clock clock,
                                 @Value("${app.flashcards.day-zone:UTC}") String dayZone,
                                 @Value("${app.flashcards.new-per-day:20}") int newPerDay) {
        if (newPerDay < 1) {
            throw new IllegalArgumentException("app.flashcards.new-per-day (FLASHCARDS_NEW_PER_DAY) must be >= 1.");
        }
        this.cards = cards;
        this.mongo = mongo;
        this.clock = clock;
        this.dayZone = ZoneId.of(dayZone);
        this.newPerDay = newPerDay;
    }

    @Override
    public int dueCount(String userId, Collection<String> courseIds) {
        return session(userId, courseIds).cards().size();
    }

    /** Cartes dues des cours {@code courseIds} (ordre du parcours) ; aucune requête si la liste est vide. */
    public List<FlashcardDeck.DueCard> dueCards(String userId, Collection<String> courseIds) {
        return session(userId, courseIds).cards();
    }

    /** Session du jour, plafond de nouvelles cartes appliqué ; aucune requête si la liste est vide. */
    public FlashcardDeck.Session session(String userId, Collection<String> courseIds) {
        if (courseIds.isEmpty()) {
            return new FlashcardDeck.Session(List.of(), 0);
        }
        List<String> ids = List.copyOf(courseIds);
        Instant now = clock.instant();
        Instant today = startOfDay(now);
        Query query = Query.query(Criteria.where("userId").is(userId).orOperator(
                Criteria.where("courseId").in(ids), Criteria.where("introducedAt").gte(today)));
        List<ReviewState> states = mongo.find(query, ReviewState.class);
        Set<String> courses = new HashSet<>(ids);
        List<ReviewState> ofCourses = states.stream().filter(s -> courses.contains(s.courseId())).toList();
        int allowed = newPerDay - introducedSince(states, today);
        return FlashcardDeck.session(ids, cards.findByCourseIdIn(ids), ofCourses, now, allowed);
    }

    /** Reste-t-il de la place aujourd'hui pour une nouvelle carte ? (1 requête de comptage) */
    public boolean canIntroduceNewCard(String userId) {
        Instant today = startOfDay(clock.instant());
        long introduced = mongo.count(Query.query(Criteria.where("userId").is(userId)
                .and("introducedAt").gte(today)), ReviewState.class);
        return introduced < newPerDay;
    }

    /** Début du jour suivant (quand une nouvelle carte refusée aujourd'hui pourra être introduite). */
    public Instant nextDay() {
        return startOfDay(clock.instant()).atZone(dayZone).plusDays(1).toInstant();
    }

    public int newPerDay() {
        return newPerDay;
    }

    private Instant startOfDay(Instant now) {
        return LocalDate.ofInstant(now, dayZone).atStartOfDay(dayZone).toInstant();
    }

    /** Nombre d'états introduits depuis {@code since} (pur). */
    static int introducedSince(List<ReviewState> states, Instant since) {
        return (int) states.stream().filter(s -> s.introducedAt() != null && !s.introducedAt().isBefore(since))
                .count();
    }
}
