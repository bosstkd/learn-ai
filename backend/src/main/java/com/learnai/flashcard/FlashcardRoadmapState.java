package com.learnai.flashcard;

import com.learnai.roadmap.LearnerFlashcards;
import com.learnai.user.LearnerTimeZones;
import com.learnai.user.LearnerZone;
import java.time.Clock;
import java.time.Instant;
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
 * défaut {@code app.flashcards.day-zone}) ; la révision d'une nouvelle carte réserve sa place atomiquement
 * ({@link NewCardQuota}, story #98). Ne dépend pas de {@code RoadmapService} (qui dépend d'elle).
 */
@Component
public class FlashcardRoadmapState implements LearnerFlashcards {

    private final FlashcardRepository cards;
    private final MongoTemplate mongo;
    private final Clock clock;
    private final LearnerTimeZones zones;
    private final int newPerDay;
    private final GlossaryFlashcards glossary;

    public FlashcardRoadmapState(FlashcardRepository cards, MongoTemplate mongo, Clock clock, LearnerTimeZones zones,
                                 @Value("${app.flashcards.new-per-day:20}") int newPerDay,
                                 GlossaryFlashcards glossary) {
        this.glossary = glossary;
        if (newPerDay < 1) {
            throw new IllegalArgumentException("app.flashcards.new-per-day (FLASHCARDS_NEW_PER_DAY) must be >= 1.");
        }
        this.cards = cards;
        this.mongo = mongo;
        this.clock = clock;
        this.zones = zones;
        this.newPerDay = newPerDay;
    }

    /** Tableau de bord : fuseau retenu pour l'apprenant (story #60 : cartes du glossaire comprises). */
    @Override
    public int dueCount(String userId, Collection<String> courseIds) {
        return session(userId, courseIds, zones.zone(userId)).cards().size();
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
        return session(userId, courseIds, LearnerZone.of(zone));
    }

    /**
     * Session du jour de l'apprenant ({@link LearnerZone#dayStart} : un fuseau entré en vigueur aujourd'hui fait
     * commencer le jour à cet instant, story #99).
     */
    public FlashcardDeck.Session session(String userId, Collection<String> courseIds, LearnerZone zone) {
        // Story #60 : cartes personnelles du glossaire (1 requête), présentes quelle que soit la roadmap, après
        // celles des cours.
        List<Flashcard> personal = glossary.cardsOf(userId);
        if (courseIds.isEmpty() && personal.isEmpty()) {
            return new FlashcardDeck.Session(List.of(), 0);
        }
        List<String> ids = new java.util.ArrayList<>(courseIds);
        if (!personal.isEmpty()) {
            ids.remove(Flashcard.GLOSSARY_COURSE);
            ids.add(Flashcard.GLOSSARY_COURSE);
        }
        Instant now = clock.instant();
        Instant today = zone.dayStart(now);
        Query query = Query.query(Criteria.where("userId").is(userId).orOperator(
                Criteria.where("courseId").in(ids), Criteria.where("introducedAt").gte(today)));
        List<ReviewState> states = mongo.find(query, ReviewState.class);
        Set<String> courses = new HashSet<>(ids);
        List<ReviewState> ofCourses = states.stream().filter(s -> courses.contains(s.courseId())).toList();
        int allowed = newPerDay - introducedSince(states, today);
        List<Flashcard> all = new java.util.ArrayList<>(courseIds.isEmpty() ? List.of()
                : cards.findByCourseIdInAndRetiredAtIsNull(List.copyOf(courseIds)));
        all.addAll(personal);
        return FlashcardDeck.session(ids, all, ofCourses, now, allowed);
    }

    /** Début du jour suivant (quand une nouvelle carte refusée aujourd'hui pourra être introduite). */
    public Instant nextDay(ZoneId zone) {
        return LearnerZone.of(zone).nextDayStart(clock.instant());
    }

    public int newPerDay() {
        return newPerDay;
    }

    /** Nombre d'états introduits depuis {@code since} (pur). */
    static int introducedSince(List<ReviewState> states, Instant since) {
        return (int) states.stream().filter(s -> s.introducedAt() != null && !s.introducedAt().isBefore(since))
                .count();
    }
}
