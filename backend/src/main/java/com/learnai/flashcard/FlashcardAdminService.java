package com.learnai.flashcard;

import com.learnai.course.CourseNotFoundException;
import com.learnai.roadmap.ContentAdminException;
import com.learnai.roadmap.CourseRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

/**
 * Story #30 : administration des flashcards d'un cours ({@code /api/admin/flashcards}). Les cartes saisies en ligne
 * ({@link OnlineFlashcard}) se créent, se modifient et se suppriment ; les autres cartes du cours (tirées de
 * l'examen, de la banque de rappel ou des fichiers) sont listées en lecture seule (elles suivent leur source).
 * Chaque écriture recharge les flashcards ({@link FlashcardSeeder#load}) : une carte supprimée est RETIRÉE (états
 * de révision gardés pendant la rétention), une carte nouvelle entre dans le paquet des apprenants qui ont validé
 * le cours. Règles : recto et verso obligatoires, au plus {@value AuthoredFlashcards#MAX_TEXT_LENGTH} caractères
 * (explication comprise), recto unique dans le cours ; identifiant = slug court (généré s'il est absent).
 */
@Service
public class FlashcardAdminService {

    private final MongoTemplate mongo;
    private final CourseRepository courses;
    private final FlashcardRepository flashcards;
    private final FlashcardSeeder seeder;
    private final Clock clock;

    public FlashcardAdminService(MongoTemplate mongo, CourseRepository courses, FlashcardRepository flashcards,
                                 FlashcardSeeder seeder, Clock clock) {
        this.mongo = mongo;
        this.courses = courses;
        this.flashcards = flashcards;
        this.seeder = seeder;
        this.clock = clock;
    }

    /** Corps de création / modification. */
    public record CardRequest(String courseId, String id, String front, String back, String explanation) {
    }

    /** Carte du cours : {@code source} = ONLINE (modifiable), EXAM, FILE ou RECALL (lecture seule). */
    public record CardView(String id, String flashcardId, String source, boolean editable, String front, String back,
                           String explanation) {
    }

    /** Cartes d'un cours ; {@code served} = faux si le cours n'a pas d'examen (aucune carte servie). */
    public record Deck(String courseId, boolean served, List<CardView> cards) {
    }

    public Deck deck(String courseId) {
        requireCourse(courseId);
        List<CardView> cards = new java.util.ArrayList<>(onlineCards(courseId).stream()
                .map(c -> new CardView(c.cardId(), Flashcard.onlineIdOf(courseId, c.cardId()), "ONLINE", true,
                        c.front(), c.back(), c.explanation()))
                .toList());
        List<Flashcard> served = flashcards.findByCourseIdInAndRetiredAtIsNull(List.of(courseId)).stream()
                .sorted(Comparator.comparingInt(Flashcard::position)).toList();
        served.stream().filter(f -> sourceOf(f) != null)
                .forEach(f -> cards.add(new CardView(f.id(), f.id(), sourceOf(f), false, f.front(), f.back(),
                        f.explanation())));
        return new Deck(courseId, !served.isEmpty(), cards);
    }

    /** Source d'une carte servie (pur) ; {@code null} pour une carte saisie en ligne (listée à part). */
    static String sourceOf(Flashcard card) {
        if (card.questionId() != null) {
            return "EXAM";
        }
        String local = card.id().substring(card.id().indexOf(':') + 1);
        if (local.startsWith(Flashcard.ONLINE_PREFIX)) {
            return null;
        }
        return local.startsWith(Flashcard.RECALL_PREFIX) ? "RECALL" : "FILE";
    }

    public CardView create(CardRequest request) {
        if (request == null || blank(request.courseId())) {
            throw ContentAdminException.invalid(ContentAdminException.INVALID_FLASHCARD, "courseId",
                    "The course is required.");
        }
        String courseId = request.courseId().trim();
        requireCourse(courseId);
        String cardId = blank(request.id()) ? UUID.randomUUID().toString().substring(0, 8)
                : request.id().trim().toLowerCase(Locale.ROOT);
        if (!AuthoredFlashcards.CARD_ID.matcher(cardId).matches()) {
            throw ContentAdminException.invalid(ContentAdminException.INVALID_FLASHCARD, "id",
                    "Use lowercase letters, digits and hyphens.");
        }
        if (mongo.exists(Query.query(Criteria.where("_id").is(OnlineFlashcard.idOf(courseId, cardId))),
                OnlineFlashcard.class)) {
            throw ContentAdminException.invalid(ContentAdminException.INVALID_FLASHCARD, "id",
                    "This id is already used in this course.");
        }
        validate(courseId, null, request);
        Instant now = clock.instant();
        OnlineFlashcard card = new OnlineFlashcard(OnlineFlashcard.idOf(courseId, cardId), courseId, cardId,
                request.front().trim(), request.back().trim(), explanation(request), now, now);
        mongo.insert(card);
        seeder.load();
        return view(card);
    }

    public CardView update(String courseId, String cardId, CardRequest request) {
        OnlineFlashcard current = find(courseId, cardId);
        if (request == null) {
            throw ContentAdminException.invalid(ContentAdminException.INVALID_FLASHCARD, "front",
                    "The front is required.");
        }
        validate(courseId, cardId, request);
        OnlineFlashcard card = new OnlineFlashcard(current.id(), courseId, cardId, request.front().trim(),
                request.back().trim(), explanation(request), current.createdAt(), clock.instant());
        mongo.save(card);
        seeder.load();
        return view(card);
    }

    public void delete(String courseId, String cardId) {
        OnlineFlashcard card = find(courseId, cardId);
        mongo.remove(Query.query(Criteria.where("_id").is(card.id())), OnlineFlashcard.class);
        seeder.load();
    }

    /** Supprime toutes les cartes saisies en ligne d'un cours (suppression du cours ; rechargement à la charge de l'appelant). */
    public void deleteCourseCards(String courseId) {
        mongo.remove(Query.query(Criteria.where("courseId").is(courseId)), OnlineFlashcard.class);
    }

    private OnlineFlashcard find(String courseId, String cardId) {
        OnlineFlashcard card = mongo.findById(OnlineFlashcard.idOf(courseId, cardId), OnlineFlashcard.class);
        if (card == null) {
            throw new ContentAdminException(404, ContentAdminException.FLASHCARD_NOT_FOUND);
        }
        return card;
    }

    private void validate(String courseId, String cardId, CardRequest request) {
        Map<String, String> errors = new LinkedHashMap<>();
        if (!text(request.front())) {
            errors.put("front", "Enter a front of 1 to " + AuthoredFlashcards.MAX_TEXT_LENGTH + " characters.");
        }
        if (!text(request.back())) {
            errors.put("back", "Enter a back of 1 to " + AuthoredFlashcards.MAX_TEXT_LENGTH + " characters.");
        }
        if (request.explanation() != null && request.explanation().length() > AuthoredFlashcards.MAX_TEXT_LENGTH) {
            errors.put("explanation", "At most " + AuthoredFlashcards.MAX_TEXT_LENGTH + " characters.");
        }
        if (!errors.containsKey("front")) {
            String front = request.front().trim();
            boolean duplicate = onlineCards(courseId).stream()
                    .anyMatch(c -> !c.cardId().equals(cardId) && c.front().trim().equalsIgnoreCase(front));
            if (duplicate) {
                errors.put("front", "Another card of this course has the same front.");
            }
        }
        if (errors.isEmpty() && courses.findById(courseId).map(com.learnai.roadmap.Course::isPublished).orElse(false)) {
            // Story #115 : carte d'un cours publié = servie aussitôt : anglais correct exigé (contrôles des fichiers).
            List<String> issues = com.learnai.course.EnglishText.issues(courseId, "flashcard",
                    textOf(request.front(), request.back(), request.explanation()), true);
            if (!issues.isEmpty()) {
                errors.put("front", ENGLISH_REQUIRED + String.join("; ", issues));
            }
        }
        if (!errors.isEmpty()) {
            throw new ContentAdminException(400, ContentAdminException.INVALID_FLASHCARD, errors);
        }
    }

    /** Début du message d'une carte de cours publié refusée pour sa langue. */
    static final String ENGLISH_REQUIRED = "A published course only accepts correct English: ";

    /**
     * Story #115 : problèmes de langue des cartes saisies en ligne du cours ({@link com.learnai.course.EnglishText},
     * texte court), une entrée par carte fautive.
     */
    public List<String> englishIssues(String courseId) {
        List<String> issues = new java.util.ArrayList<>();
        for (OnlineFlashcard card : onlineCards(courseId)) {
            issues.addAll(com.learnai.course.EnglishText.issues(courseId, "flashcard " + card.cardId(),
                    textOf(card.front(), card.back(), card.explanation()), true));
        }
        return issues;
    }

    private static String textOf(String front, String back, String explanation) {
        return front + "\n" + back + "\n" + (explanation == null ? "" : explanation);
    }

    private List<OnlineFlashcard> onlineCards(String courseId) {
        return mongo.find(Query.query(Criteria.where("courseId").is(courseId)), OnlineFlashcard.class).stream()
                .sorted(Comparator.comparing(OnlineFlashcard::createdAt).thenComparing(OnlineFlashcard::id)).toList();
    }

    private void requireCourse(String courseId) {
        if (!courses.existsById(courseId)) {
            throw new CourseNotFoundException();
        }
    }

    private static CardView view(OnlineFlashcard c) {
        return new CardView(c.cardId(), Flashcard.onlineIdOf(c.courseId(), c.cardId()), "ONLINE", true, c.front(),
                c.back(), c.explanation());
    }

    private static String explanation(CardRequest request) {
        return blank(request.explanation()) ? null : request.explanation().trim();
    }

    private static boolean text(String value) {
        return value != null && !value.isBlank() && value.length() <= AuthoredFlashcards.MAX_TEXT_LENGTH;
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
