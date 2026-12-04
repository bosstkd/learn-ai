package com.learnai.flashcard;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.exam.ExamCatalog;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Component;

/**
 * Flashcards RÉDIGÉES pour un cours, en plus de celles tirées des questions de son examen (motif
 * {@code FLASHCARD_PATTERN}, défaut {@code classpath*:flashcards/*.json}, fichier facultatif
 * {@code <courseId>.json}) : {@code {courseId, cards:[{id, front, back, explanation?}]}}. Identifiants propres
 * (indépendants des questions d'examen : renommer ou retirer une question ne touche pas ces cartes). Lus et validés
 * au démarrage : cours sans examen (donc hors roadmap), identifiant invalide ou en double, recto/verso vide =>
 * démarrage refusé.
 */
@Component
public class AuthoredFlashcards {

    /** Identifiant d'une carte rédigée : slug court. */
    static final Pattern CARD_ID = Pattern.compile("[a-z0-9][a-z0-9-]{0,62}");
    static final int MAX_TEXT_LENGTH = 500;

    /** Contenu d'un fichier. */
    public record Deck(String courseId, List<Card> cards) {
    }

    /** Carte rédigée (anglais, code en ligne entre accents graves comme les examens). */
    public record Card(String id, String front, String back, String explanation) {
    }

    private final Map<String, Deck> decks;

    public AuthoredFlashcards(ObjectMapper objectMapper, ResourcePatternResolver resolver, ExamCatalog exams,
                              @Value("${app.flashcards.pattern:classpath*:flashcards/*.json}") String pattern)
            throws IOException {
        Map<String, Deck> read = new TreeMap<>();
        for (Resource resource : resolver.getResources(pattern)) {
            String name = resource.getFilename();
            if (name == null || !name.endsWith(".json")) {
                continue;
            }
            String courseId = name.substring(0, name.length() - ".json".length());
            Deck deck = read(objectMapper, resource);
            validate(deck, courseId, exams.find(courseId).isPresent());
            read.put(courseId, deck);
        }
        this.decks = Collections.unmodifiableMap(read);
    }

    private static Deck read(ObjectMapper objectMapper, Resource resource) {
        try (InputStream in = resource.getInputStream()) {
            return objectMapper.readValue(in, Deck.class);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read flashcards " + resource, e);
        }
    }

    /** Règles d'un fichier (pur). */
    static void validate(Deck deck, String fileCourseId, boolean courseHasExam) {
        String where = "flashcards/" + fileCourseId + ".json: ";
        require(deck != null && fileCourseId.equals(deck.courseId()), where + "courseId must match the file name");
        require(courseHasExam, where + "unknown course (no exam for " + fileCourseId + ")");
        require(deck.cards() != null && !deck.cards().isEmpty(), where + "at least one card is required");
        Set<String> ids = new HashSet<>();
        Set<String> fronts = new HashSet<>();
        for (Card card : deck.cards()) {
            require(card != null && card.id() != null && CARD_ID.matcher(card.id()).matches(),
                    where + "invalid card id " + (card == null ? null : card.id()));
            require(ids.add(card.id()), where + "duplicate card id " + card.id());
            require(text(card.front()) && text(card.back()), where + "card " + card.id() + " needs a front and a back");
            require(card.explanation() == null || card.explanation().length() <= MAX_TEXT_LENGTH,
                    where + "explanation of card " + card.id() + " is too long");
            require(fronts.add(card.front().trim()), where + "duplicate front " + card.front());
        }
    }

    private static boolean text(String value) {
        return value != null && !value.isBlank() && value.length() <= MAX_TEXT_LENGTH;
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }

    /** Cartes rédigées d'un cours (vide si aucun fichier), positions à partir de {@code firstPosition}. */
    public List<Flashcard> cardsOf(String courseId, int firstPosition) {
        Deck deck = decks.get(courseId);
        if (deck == null) {
            return List.of();
        }
        List<Flashcard> cards = new ArrayList<>();
        int position = firstPosition;
        for (Card card : deck.cards()) {
            cards.add(new Flashcard(Flashcard.authoredIdOf(courseId, card.id()), courseId, null, position++,
                    card.front().trim(), card.back().trim(), card.explanation()));
        }
        return cards;
    }

    /** Fichiers lus, par cours. */
    public Map<String, Deck> decks() {
        return decks;
    }
}
