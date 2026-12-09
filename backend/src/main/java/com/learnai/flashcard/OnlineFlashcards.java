package com.learnai.flashcard;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

/**
 * Story #30 : flashcards saisies en ligne ({@link OnlineFlashcard}), lues par {@link FlashcardSeeder} à chaque
 * chargement (1 requête). {@link #none()} : aucune (tests).
 */
@Component
public class OnlineFlashcards {

    private final MongoTemplate mongo;

    public OnlineFlashcards(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    /** Aucune carte saisie en ligne. */
    public static OnlineFlashcards none() {
        return new OnlineFlashcards(null);
    }

    /** Cartes saisies en ligne, par cours, dans l'ordre de création. */
    public Map<String, List<OnlineFlashcard>> byCourse() {
        if (mongo == null) {
            return Map.of();
        }
        return mongo.findAll(OnlineFlashcard.class).stream()
                .sorted(Comparator.comparing(OnlineFlashcard::createdAt, Comparator.nullsFirst(Comparator.naturalOrder()))
                        .thenComparing(OnlineFlashcard::id))
                .collect(Collectors.groupingBy(OnlineFlashcard::courseId, TreeMap::new, Collectors.toList()));
    }

    /** Cartes servies d'un cours (pur), positions à partir de {@code first}. */
    static List<Flashcard> cardsOf(List<OnlineFlashcard> cards, int first) {
        List<Flashcard> result = new ArrayList<>();
        int position = first;
        for (OnlineFlashcard card : cards) {
            result.add(new Flashcard(Flashcard.onlineIdOf(card.courseId(), card.cardId()), card.courseId(), null,
                    position++, com.learnai.i18n.LocalizedText.of(card.front().trim(), trimmed(card.frontFr())),
                    com.learnai.i18n.LocalizedText.of(card.back().trim(), trimmed(card.backFr())),
                    com.learnai.i18n.LocalizedText.of(card.explanation(), trimmed(card.explanationFr())), null));
        }
        return result;
    }

    private static String trimmed(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
