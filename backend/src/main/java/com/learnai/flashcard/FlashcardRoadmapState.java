package com.learnai.flashcard;

import com.learnai.roadmap.LearnerFlashcards;
import com.learnai.user.LearnerTimeZones;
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
 * première révision date d'aujourd'hui, jour du fuseau DE L'APPRENANT ({@link LearnerTimeZones}, story #94 ; par
 * défaut {@code app.flashcards.day-zone}). Ne dépend pas de {@code RoadmapService} (qui dépend d'elle).
 */
@Component
public class FlashcardRoadmapState implements LearnerFlashcards {

    private final FlashcardRepository cards;
    private final MongoTemplate mongo;
    private final Clock clock;
    private final LearnerTimeZones zones;
    private final int newPerDay;

    public FlashcardRoadmapState(FlashcardRepository cards, MongoTemplate mongo, Clock clock, LearnerTimeZones zones,
                                 @Value("${app.flashcards.new-per-day:20}") int newPerDay) {
        if (newPerDay < 1) {
            throw new IllegalArgumentException("app.flashcards.new-per-day (FLASHCARDS_NEW_PER_DAY) must be >= 1.");
        }
        this.cards = cards;
        this.mongo = mongo;
        this.clock = clock;
        this.zones = zones;
        this.newPerDay = newPerDay;
    }

    /** Tableau de bord : fuseau retenu pour l'apprenant (1 lecture de plus si un cours est validé). */
    @Override
    public int dueCount(String userId, Collection<String> courseIds) {
        if (courseIds.isEmpty()) {
            return 0;
        }
        return session(userId, courseIds, zones.zoneOf(userId)).cards().size();
    }

    /** Cartes dues des cours {@code courseIds} (ordre du parcours) ; aucune requête si la liste est vide. */
    public List<FlashcardDeck.DueCard> dueCards(String userId, Collection<String> courseIds, ZoneId zone) {
        return session(userId, courseIds, zone).cards();
    }

    /**
     * Session du jour (jour du fuseau {@code zone}), plafond de nouvelles cartes appliqué ; aucune requête si la
     * liste est vide.
     */
    public FlashcardDeck.Session session(String userId, Collection<String> courseIds, ZoneId zone) {
        if (courseIds.isEmpty()) {
            return new FlashcardDeck.Session(List.of(), 0);
        }
        List<String> ids = List.copyOf(courseIds);
        Instant now = clock.instant();
        Instant today = startOfDay(now, zone);
        Query query = Query.query(Criteria.where("userId").is(userId).orOperator(
                Criteria.where("courseId").in(ids), Criteria.where("introducedAt").gte(today)));
        List<ReviewState> states = mongo.find(query, ReviewState.class);
        Set<String> courses = new HashSet<>(ids);
        List<ReviewState> ofCourses = states.stream().filter(s -> courses.contains(s.courseId())).toList();
        int allowed = newPerDay - introducedSince(states, today);
        return FlashcardDeck.session(ids, cards.findByCourseIdIn(ids), ofCourses, now, allowed);
    }

    /** Reste-t-il de la place aujourd'hui pour une nouvelle carte ? (1 requête de comptage) */
    public boolean canIntroduceNewCard(String userId, ZoneId zone) {
        Instant today = startOfDay(clock.instant(), zone);
        long introduced = mongo.count(Query.query(Criteria.where("userId").is(userId)
                .and("introducedAt").gte(today)), ReviewState.class);
        return introduced < newPerDay;
    }

    /** Début du jour suivant (quand une nouvelle carte refusée aujourd'hui pourra être introduite). */
    public Instant nextDay(ZoneId zone) {
        return startOfDay(clock.instant(), zone).atZone(zone).plusDays(1).toInstant();
    }

    public int newPerDay() {
        return newPerDay;
    }

    private static Instant startOfDay(Instant now, ZoneId zone) {
        return LocalDate.ofInstant(now, zone).atStartOfDay(zone).toInstant();
    }

    /** Nombre d'états introduits depuis {@code since} (pur). */
    static int introducedSince(List<ReviewState> states, Instant since) {
        return (int) states.stream().filter(s -> s.introducedAt() != null && !s.introducedAt().isBefore(since))
                .count();
    }
}
