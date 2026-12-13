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
    /** Story #128 : cartes françaises par cours puis identifiant de carte. */
    private final Map<String, Map<String, Card>> french;

    public AuthoredFlashcards(ObjectMapper objectMapper, ResourcePatternResolver resolver, ExamCatalog exams,
                              String pattern) throws IOException {
        this(objectMapper, resolver, exams, pattern, com.learnai.i18n.ContentTranslations.none());
    }

    /**
     * {@code translations} (story #128) : fichiers {@code i18n/fr/flashcards/<courseId>.json} (même format) ;
     * cartes différentes de l'anglais (identifiant inconnu ou absent) => démarrage refusé, textes absents signalés.
     */
    @org.springframework.beans.factory.annotation.Autowired
    public AuthoredFlashcards(ObjectMapper objectMapper, ResourcePatternResolver resolver, ExamCatalog exams,
                              @Value("${app.flashcards.pattern:classpath*:flashcards/*.json}") String pattern,
                              com.learnai.i18n.ContentTranslations translations)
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
        Map<String, Map<String, Card>> fr = new TreeMap<>();
        List<String> errors = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        translations.files("flashcards", "json").forEach((courseId, resource) -> {
            Deck english = read.get(courseId);
            Deck deck = read(objectMapper, resource);
            com.learnai.i18n.TranslationConsistency.Report report = compare(courseId, english, deck);
            errors.addAll(report.errors());
            missing.addAll(report.missing());
            Map<String, Card> byId = new java.util.HashMap<>();
            if (deck.cards() != null) {
                deck.cards().forEach(c -> byId.put(c.id(), c));
            }
            fr.put(courseId, byId);
        });
        new com.learnai.i18n.TranslationConsistency.Report(errors, missing).requireConsistent();
        if (!missing.isEmpty()) {
            org.slf4j.LoggerFactory.getLogger(AuthoredFlashcards.class)
                    .warn("Authored flashcards: {} French text(s) missing (English served): {}", missing.size(), missing);
        }
        this.french = Collections.unmodifiableMap(fr);
    }

    /** Contrôle d'un paquet français contre l'anglais (pur, story #128). */
    static com.learnai.i18n.TranslationConsistency.Report compare(String courseId, Deck english, Deck french) {
        String scope = "flashcards:" + courseId;
        if (english == null) {
            return new com.learnai.i18n.TranslationConsistency.Report(
                    List.of(scope + ": no English flashcards for this French file"), List.of());
        }
        List<com.learnai.i18n.TranslationConsistency.QuestionShape> en = english.cards().stream()
                .map(c -> shape(c)).toList();
        List<com.learnai.i18n.TranslationConsistency.QuestionShape> fr = french == null || french.cards() == null
                ? List.of() : french.cards().stream().filter(java.util.Objects::nonNull).map(c -> shape(c)).toList();
        return com.learnai.i18n.TranslationConsistency.questions(scope, en, fr);
    }

    private static com.learnai.i18n.TranslationConsistency.QuestionShape shape(Card c) {
        Map<String, String> texts = new java.util.LinkedHashMap<>();
        texts.put("front", c.front());
        texts.put("back", c.back());
        texts.put("explanation", c.explanation());
        return new com.learnai.i18n.TranslationConsistency.QuestionShape(c.id(), null, List.of(), null, false,
                List.of(), texts);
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
        Map<String, Card> fr = french.getOrDefault(courseId, Map.of());
        for (Card card : deck.cards()) {
            Card f = fr.get(card.id());
            cards.add(new Flashcard(Flashcard.authoredIdOf(courseId, card.id()), courseId, null, position++,
                    com.learnai.i18n.LocalizedText.of(card.front().trim(), f == null || f.front() == null ? null
                            : f.front().trim()),
                    com.learnai.i18n.LocalizedText.of(card.back().trim(), f == null || f.back() == null ? null
                            : f.back().trim()),
                    com.learnai.i18n.LocalizedText.of(card.explanation(), f == null ? null : f.explanation()),
                    null));
        }
        return cards;
    }

    /** Fichiers lus, par cours. */
    public Map<String, Deck> decks() {
        return decks;
    }
}
