package com.learnai.flashcard;

import com.learnai.activity.LearningActivity;
import com.learnai.activity.ActivityKind;
import com.learnai.exam.ExamAnswered;
import com.learnai.roadmap.RoadmapResponse;
import com.learnai.roadmap.RoadmapService;
import com.learnai.roadmap.Status;
import com.learnai.user.LearnerTimeZones;
import com.learnai.user.LearnerZone;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

/**
 * Révisions par répétition espacée (story #24). Le paquet d'un apprenant n'est pas stocké : il est DÉDUIT des cours
 * validés (par examen ou positionnement) de la roadmap — les cartes d'un cours y entrent dès qu'il est validé,
 * nouvelles donc dues tout de suite. Seul l'état SM-2 de chaque carte révisée est écrit
 * ({@code flashcard_review_states}, un document par apprenant+carte, écriture conditionnelle).
 */
@Service
public class FlashcardService {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(FlashcardService.class);

    private final FlashcardRepository cards;
    private final ReviewStateRepository states;
    private final FlashcardRoadmapState deck;
    private final RoadmapService roadmaps;
    private final MongoTemplate mongo;
    private final Clock clock;
    private final LearnerTimeZones zones;
    private final NewCardQuota quota;
    private final FlashcardStateBackups backups;

    private final LearningActivity activity;
    private final ReviewSessions sessions;
    private final GlossaryFlashcards glossary;

    public FlashcardService(FlashcardRepository cards, ReviewStateRepository states, FlashcardRoadmapState deck,
                            RoadmapService roadmaps, MongoTemplate mongo, Clock clock, LearnerTimeZones zones,
                            NewCardQuota quota, FlashcardStateBackups backups,
                            LearningActivity activity, ReviewSessions sessions, GlossaryFlashcards glossary) {
        this.glossary = glossary;
        this.activity = activity;
        this.sessions = sessions;
        this.quota = quota;
        this.backups = backups;
        this.cards = cards;
        this.states = states;
        this.deck = deck;
        this.roadmaps = roadmaps;
        this.mongo = mongo;
        this.clock = clock;
        this.zones = zones;
    }

    /** Session du jour (fuseau par défaut ou retenu pour l'apprenant). */
    public DueFlashcards due(String userId, String roadmapId) {
        return due(userId, roadmapId, null);
    }

    /**
     * Session du jour : cartes dues des cours validés de la roadmap (défaut si absente), « jour » du fuseau
     * {@code timeZone} (en-tête du navigateur ; absent = fuseau retenu pour l'apprenant) ; 4 ou 5 requêtes.
     * Story #101 : la réponse signale un changement de fuseau EN ATTENTE ({@link DueFlashcards#timeZone()}).
     *
     * @throws com.learnai.user.InvalidTimeZoneException fuseau inconnu (400)
     */
    public DueFlashcards due(String userId, String roadmapId, String timeZone) {
        LearnerTimeZones.Status zoneStatus = zones.status(userId, timeZone);
        LearnerZone zone = zoneStatus.effective();
        String id = RoadmapService.roadmapIdOrDefault(roadmapId);
        RoadmapResponse roadmap = roadmaps.progressOf(userId, id);
        List<String> validated = RoadmapService.validatedCourseIds(roadmap);
        Map<String, String> titles = new HashMap<>();
        roadmap.steps().forEach(s -> s.courses().forEach(c -> titles.put(c.id(), c.title())));
        FlashcardDeck.Session session = deck.session(userId, validated, zone);
        List<FlashcardDeck.DueCard> due = session.cards();
        Instant now = clock.instant();
        List<DueFlashcards.CardView> views = due.stream()
                .map(d -> DueFlashcards.CardView.of(d, titles.get(d.card().courseId()), now))
                .toList();
        long fresh = due.stream().filter(d -> d.state() == null).count();
        return new DueFlashcards(id, views.size(), (int) fresh, validated.size(), views, session.newLater(),
                deck.newPerDay(), DueFlashcards.TimeZoneView.of(zoneStatus));
    }

    /** Story #132 : nombre maximal de cartes dont les textes sont relus en une requête. */
    public static final int MAX_TEXTS = 200;

    /**
     * Story #132 : textes (recto, verso, explication, titre du cours) des cartes {@code ids} dans la langue de la
     * requête, pour relire une séance commencée après un changement de langue SANS en ouvrir une nouvelle : rien
     * n'est écrit (ni état SM-2, ni séance, ni quota, ni jour d'apprentissage) ; même identifiant dans toutes les
     * langues. Seules les cartes en service des cours validés de la roadmap sont renvoyées (les autres sont
     * ignorées) ; au plus {@link #MAX_TEXTS} identifiants distincts lus.
     */
    public CardTexts texts(String userId, String roadmapId, List<String> ids) {
        String id = RoadmapService.roadmapIdOrDefault(roadmapId);
        List<String> wanted = ids == null ? List.of()
                : ids.stream().filter(s -> s != null && !s.isBlank()).distinct().limit(MAX_TEXTS).toList();
        if (wanted.isEmpty()) {
            return new CardTexts(id, List.of());
        }
        RoadmapResponse roadmap = roadmaps.progressOf(userId, id);
        java.util.Set<String> validated = new java.util.HashSet<>(RoadmapService.validatedCourseIds(roadmap));
        Map<String, Flashcard> found = new HashMap<>();
        cards.findAllById(wanted).forEach(c -> found.put(c.id(), c));
        // Story #60 : cartes du glossaire ajoutées par l'apprenant.
        if (wanted.stream().anyMatch(w -> Flashcard.glossaryTermOf(w) != null)) {
            glossary.cardsOf(userId).forEach(c -> found.put(c.id(), c));
            validated.add(Flashcard.GLOSSARY_COURSE);
        }
        List<CardTexts.CardText> texts = wanted.stream().map(found::get)
                .filter(c -> c != null && c.active() && validated.contains(c.courseId()))
                .map(c -> new CardTexts.CardText(c.id(), c.courseId(), courseTitle(roadmap, c.courseId()),
                        c.servedFront(), c.servedBack(), c.servedExplanation()))
                .toList();
        return new CardTexts(id, texts);
    }

    public ReviewOutcome review(String userId, String cardId, String ratingValue) {
        return review(userId, cardId, ratingValue, null);
    }

    /**
     * Enregistre l'auto-évaluation d'une carte due et calcule sa prochaine échéance (SM-2), au minuit du fuseau
     * {@code timeZone} (en-tête du navigateur, retenu pour l'apprenant ; absent = fuseau retenu ou par défaut).
     * Note sous GOOD : la carte est aussi à répéter dans la séance du jour ({@code repeatToday}, {@code card}).
     * Une répétition du jour ne change pas l'état SM-2 (intervalle, facteur, échéance) : GOOD/EASY la termine,
     * AGAIN/HARD la fait revenir encore.
     *
     * @throws InvalidRatingException note absente ou inconnue (400)
     * @throws FlashcardNotFoundException carte inconnue (404)
     * @throws FlashcardNotInDeckException cours de la carte non validé (403)
     * @throws FlashcardNotDueException carte pas encore due, révisée au même moment ailleurs, ou nouvelle carte
     *                                   alors que le plafond journalier de nouvelles cartes est atteint (409)
     * @throws com.learnai.user.InvalidTimeZoneException fuseau inconnu (400)
     */
    public ReviewOutcome review(String userId, String cardId, String ratingValue, String timeZone) {
        Rating rating = Rating.parse(ratingValue).orElseThrow(InvalidRatingException::new);
        LearnerTimeZones.parse(timeZone); // 400 avant toute lecture
        // Story #60 : carte du glossaire = seulement si l'apprenant a ajouté le terme (aucun cours à valider).
        boolean personal = Flashcard.glossaryTermOf(cardId) != null;
        Flashcard card = (personal ? glossary.card(userId, cardId) : cards.findById(cardId))
                .filter(Flashcard::active).orElseThrow(FlashcardNotFoundException::new);
        RoadmapResponse roadmap = personal ? null : roadmaps.roadmapForCourse(userId, card.courseId());
        if (!personal && !RoadmapService.validatedCourseIds(roadmap).contains(card.courseId())) {
            throw new FlashcardNotInDeckException();
        }
        Instant now = clock.instant();
        String key = ReviewState.key(userId, cardId);
        ReviewState current = states.findById(key).orElse(null);
        if (current != null && !current.isDue(now)) {
            throw new FlashcardNotDueException(current.dueAt());
        }
        LearnerZone learnerZone = zones.remember(userId, timeZone);
        ZoneId zone = learnerZone.zone();
        // Nouvelle carte : place du jour réservée ATOMIQUEMENT (story #98), avant l'écriture de l'état.
        if (current == null && !quota.reserve(userId, cardId, learnerZone, deck.newPerDay())) {
            throw new FlashcardNotDueException(learnerZone.nextDayStart(now));
        }
        ReviewState updated = current != null && current.isRepeat(now)
                ? repeated(current, rating, now)
                : scheduled(current, key, userId, card, rating, now, zone);
        if (current == null) {
            try {
                mongo.insert(updated);
            } catch (DuplicateKeyException e) { // première révision simultanée : l'autre a gagné (et garde la place)
                throw new FlashcardNotDueException(states.findById(key).map(ReviewState::dueAt).orElse(null));
            } catch (RuntimeException e) {
                if (!states.existsById(key)) {
                    quota.release(userId, cardId, learnerZone); // rien d'enregistré : la place est rendue
                }
                throw e;
            }
        } else {
            Query unchanged = Query.query(Criteria.where("_id").is(key).and("reviews").is(current.reviews()));
            if (mongo.findAndReplace(unchanged, updated) == null) {
                throw new FlashcardNotDueException(states.findById(key).map(ReviewState::dueAt).orElse(null));
            }
        }
        backups.save(updated); // story #100 : copie de secours (déploiement progressif)
        activity.record(userId, ActivityKind.FLASHCARD_REVIEW, zone); // story #29 : jour d'apprentissage
        sessions.countRating(userId, now); // story #126 : notes et durée des séances comptées par le serveur
        boolean repeatToday = updated.isRepeat(now);
        DueFlashcards.CardView again = repeatToday
                ? DueFlashcards.CardView.of(card, updated, courseTitle(roadmap, card.courseId()), now) : null;
        return new ReviewOutcome(cardId, rating, updated.repetitions(), updated.intervalDays(),
                updated.easeFactor(), updated.dueAt(), now, repeatToday, again);
    }

    /**
     * Story #56 : réponse à une question de RAPPEL en fin de section ({@code recall/}) reportée dans la répétition
     * espacée de la flashcard {@code cardId} (story #110 : carte de la question de RAPPEL,
     * {@link Flashcard#recallIdOf}) : juste = GOOD, fausse =
     * AGAIN. Aucun contrôle de paquet (le cours n'a pas à être validé : la carte entrera dans le paquet avec cet
     * état, donc déjà programmée) ni de plafond de nouvelles cartes ({@code introducedAt} reste null : le rappel
     * n'est pas une séance de flashcards). Carte déjà suivie et pas encore due : une bonne réponse ne change rien,
     * une mauvaise la fait échouer (SM-2). Carte absente/retirée ou écriture concurrente : rien n'est programmé
     * ({@code scheduled} faux). Fuseau : comme {@link #review}.
     *
     * @throws com.learnai.user.InvalidTimeZoneException fuseau inconnu (400)
     */
    public RecallScheduling recordRecall(String userId, String cardId, boolean correct, String timeZone) {
        return recordAnswer(userId, cardId, correct, timeZone);
    }

    /**
     * Story #112 : les questions posées par une tentative d'examen programment leurs flashcards
     * ({@link Flashcard#idOf}) comme une réponse de rappel ({@link #recordRecall} : juste = GOOD, fausse = AGAIN, sans
     * contrôle de paquet ni de plafond). Ainsi un cours validé n'apporte plus en NOUVELLES cartes que les questions
     * de sa banque jamais posées (au lieu de la banque entière) : le plafond quotidien
     * ({@code FLASHCARDS_NEW_PER_DAY}) n'est plus atteint par un seul cours. Jamais bloquant pour l'examen : une
     * erreur est journalisée (WARN).
     */
    @EventListener
    public void onExamAnswered(ExamAnswered event) {
        event.answers().forEach((questionId, correct) -> {
            try {
                recordAnswer(event.userId(), Flashcard.idOf(event.courseId(), questionId), correct, event.timeZone());
            } catch (RuntimeException e) {
                log.warn("Exam answer not scheduled as a flashcard review ({}:{}): {}", event.courseId(), questionId,
                        e.toString());
            }
        });
    }

    private RecallScheduling recordAnswer(String userId, String cardId, boolean correct, String timeZone) {
        LearnerTimeZones.parse(timeZone);
        Flashcard card = cards.findById(cardId).filter(Flashcard::active).orElse(null);
        if (card == null) {
            return RecallScheduling.notScheduled(cardId, null);
        }
        Rating rating = correct ? Rating.GOOD : Rating.AGAIN;
        Instant now = clock.instant();
        String key = ReviewState.key(userId, cardId);
        ReviewState current = states.findById(key).orElse(null);
        if (current != null && correct && !current.isDue(now)) {
            return RecallScheduling.notScheduled(cardId, current);
        }
        ZoneId zone = zones.remember(userId, timeZone).zone();
        ReviewState updated;
        if (current == null) {
            Sm2.State next = Sm2.next(Sm2.State.NEW, rating);
            updated = new ReviewState(key, userId, cardId, card.courseId(), next.repetitions(), next.intervalDays(),
                    next.easeFactor(), Sm2.dueAt(now, next.intervalDays(), zone), now, rating, 1, null,
                    Sm2.repeatToday(rating) ? Sm2.endOfDay(now, zone) : null);
            try {
                mongo.insert(updated);
            } catch (DuplicateKeyException e) { // révision simultanée : elle l'emporte
                return RecallScheduling.notScheduled(cardId, states.findById(key).orElse(null));
            }
        } else {
            updated = current.isRepeat(now) ? repeated(current, rating, now)
                    : scheduled(current, key, userId, card, rating, now, zone);
            Query unchanged = Query.query(Criteria.where("_id").is(key).and("reviews").is(current.reviews()));
            if (mongo.findAndReplace(unchanged, updated) == null) {
                return RecallScheduling.notScheduled(cardId, states.findById(key).orElse(null));
            }
        }
        backups.save(updated);
        return new RecallScheduling(cardId, true, rating, updated.intervalDays(), updated.dueAt());
    }

    /**
     * Effet d'une réponse de rappel sur la répétition espacée : {@code scheduled} = état SM-2 écrit avec
     * {@code rating} ; {@code intervalDays}/{@code dueAt} = échéance de la carte (null si elle n'a pas d'état).
     */
    public record RecallScheduling(String cardId, boolean scheduled, Rating rating, Integer intervalDays,
                                   Instant dueAt) {

        /** Rien programmé, état inconnu (story #125 : réponse « livre ouvert »). */
        public static RecallScheduling notScheduled(String cardId) {
            return notScheduled(cardId, null);
        }

        static RecallScheduling notScheduled(String cardId, ReviewState state) {
            return new RecallScheduling(cardId, false, null, state == null ? null : state.intervalDays(),
                    state == null ? null : state.dueAt());
        }
    }

    /** Révision programmée (SM-2) ; note sous GOOD => répétition jusqu'à la fin du jour. */
    private static ReviewState scheduled(ReviewState current, String key, String userId, Flashcard card,
                                         Rating rating, Instant now, ZoneId zone) {
        Sm2.State next = Sm2.next(current == null ? Sm2.State.NEW : current.sm2(), rating);
        return new ReviewState(key, userId, card.id(), card.courseId(), next.repetitions(),
                next.intervalDays(), next.easeFactor(), Sm2.dueAt(now, next.intervalDays(), zone), now, rating,
                current == null ? 1 : current.reviews() + 1, current == null ? now : current.introducedAt(),
                Sm2.repeatToday(rating) ? Sm2.endOfDay(now, zone) : null);
    }

    /** Répétition du jour : état SM-2 et échéance inchangés ; GOOD/EASY termine la répétition. */
    private static ReviewState repeated(ReviewState current, Rating rating, Instant now) {
        return new ReviewState(current.id(), current.userId(), current.cardId(), current.courseId(),
                current.repetitions(), current.intervalDays(), current.easeFactor(), current.dueAt(), now, rating,
                current.reviews() + 1, current.introducedAt(), Sm2.repeatToday(rating) ? current.repeatUntil() : null);
    }

    private static String courseTitle(RoadmapResponse roadmap, String courseId) {
        if (roadmap == null) {
            return null;
        }
        return roadmap.steps().stream().flatMap(s -> s.courses().stream()).filter(c -> c.id().equals(courseId))
                .map(RoadmapResponse.CourseView::title).findFirst().orElse(null);
    }

    /**
     * Résultat d'une révision : nouvel état SM-2 et prochaine échéance ; {@code repeatToday} : la carte revient
     * dans la séance du jour, {@code card} = la carte à remettre en fin de séance (null sinon).
     */
    public record ReviewOutcome(String cardId, Rating rating, int repetitions, int intervalDays, double easeFactor,
                                Instant dueAt, Instant reviewedAt, boolean repeatToday,
                                DueFlashcards.CardView card) {
    }
}
