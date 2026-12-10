package com.learnai.flashcard;

import com.learnai.i18n.ContentLocale;
import com.learnai.i18n.LocalizedText;
import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.PersistenceCreator;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

/**
 * Flashcard d'un cours (collection {@code flashcards}), tirée d'une question de la banque d'examen du cours
 * ({@link FlashcardSeeder}) : contenu en anglais déjà relu (registre des relectures). {@code front} = question
 * (rappel actif, sans les options) ; {@code back} = bonne réponse ; {@code explanation} = rappel de la notion.
 * {@code id} = {@link #idOf} ({@code courseId:questionId} ; question renommée : {@link FlashcardRenames}) ;
 * {@code position} = ordre de la question dans la banque.
 * <p>
 * Cartes RÉDIGÉES (fichiers {@code flashcards/<courseId>.json}, {@link AuthoredFlashcards}) : {@code questionId}
 * null, {@code id} = {@link #authoredIdOf} ({@code courseId:card-<id>}, indépendant des questions d'examen),
 * {@code position} après les questions de l'examen.
 * <p>
 * {@code retiredAt} (story #98) : carte RETIRÉE (question ou carte rédigée disparue du catalogue) : absente des
 * paquets et des révisions, mais gardée avec les états de révision qui la visent pendant
 * {@code app.flashcards.retired-retention} (une version plus récente peut la remettre en service lors d'un
 * déploiement progressif) ; null = en service (constructeur 7 arguments).
 * <p>
 * Story #128 : recto, verso et explication stockés par langue ({@link LocalizedText} {@code {en, fr}}).
 */
@Document(collection = "flashcards")
public record Flashcard(@Id String id, @Indexed(name = "ix_flashcards_course") String courseId, String questionId,
                        int position, @Field("front") LocalizedText frontText, @Field("back") LocalizedText backText,
                        @Field("explanation") LocalizedText explanationText, Instant retiredAt) {

    @PersistenceCreator
    public Flashcard {
    }

    /** Carte aux textes anglais seuls (story #128 : variante française avec le constructeur canonique). */
    public Flashcard(String id, String courseId, String questionId, int position, String front, String back,
                     String explanation, Instant retiredAt) {
        this(id, courseId, questionId, position, LocalizedText.of(front), LocalizedText.of(back),
                LocalizedText.of(explanation), retiredAt);
    }

    /** Recto anglais (référence ; par langue : {@link #frontText}). */
    public String front() {
        return LocalizedText.englishOf(frontText);
    }

    /** Verso anglais. */
    public String back() {
        return LocalizedText.englishOf(backText);
    }

    /** Explication anglaise. */
    public String explanation() {
        return LocalizedText.englishOf(explanationText);
    }

    /** Recto servi (langue du contenu de la requête, story #128). */
    public String servedFront() {
        return ContentLocale.text("card:" + id + ".front", frontText);
    }

    public String servedBack() {
        return ContentLocale.text("card:" + id + ".back", backText);
    }

    public String servedExplanation() {
        return ContentLocale.text("card:" + id + ".explanation", explanationText);
    }

    /** Carte d'une question de rappel : {@code courseId:recall-<id>} (story #110). */
    public static String recallIdOf(String courseId, String questionId) {
        return idOf(courseId, RECALL_PREFIX + questionId);
    }

    /** Carte en service. */
    public Flashcard(String id, String courseId, String questionId, int position, String front, String back,
                     String explanation) {
        this(id, courseId, questionId, position, front, back, explanation, null);
    }

    /** Préfixe des cartes rédigées : jamais confondues avec une question d'examen. */
    public static final String AUTHORED_PREFIX = "card-";
    /** Préfixe des cartes tirées de la banque de RAPPEL (story #110, {@code RecallBank}). */
    public static final String RECALL_PREFIX = "recall-";

    public static String idOf(String courseId, String questionId) {
        return courseId + ":" + questionId;
    }

    /** Préfixe des cartes saisies dans l'administration (story #30, {@link OnlineFlashcards}). */
    public static final String ONLINE_PREFIX = "online-";

    /** Carte saisie en ligne : {@code courseId:online-<id>}. */
    public static String onlineIdOf(String courseId, String cardId) {
        return idOf(courseId, ONLINE_PREFIX + cardId);
    }

    public static String authoredIdOf(String courseId, String cardId) {
        return idOf(courseId, AUTHORED_PREFIX + cardId);
    }

    /** Préfixe des cartes générées à partir des POINTS CLÉS des sections (story #59, {@link KeyTakeawayFlashcards}). */
    public static final String TAKEAWAY_PREFIX = "takeaway-";

    /** Carte du point clé {@code n} (à partir de 1) de la section {@code section} : {@code courseId:takeaway-s3-2}. */
    public static String takeawayIdOf(String courseId, int section, int n) {
        return idOf(courseId, TAKEAWAY_PREFIX + "s" + section + "-" + n);
    }

    /** Story #60 : cours FICTIF des cartes personnelles tirées du glossaire ({@link GlossaryFlashcards}). */
    public static final String GLOSSARY_COURSE = "glossary";

    /** Carte du terme de glossaire {@code termId} : {@code glossary:<termId>}. */
    public static String glossaryIdOf(String termId) {
        return idOf(GLOSSARY_COURSE, termId);
    }

    /** Id du terme d'une carte de glossaire, null si {@code cardId} n'en est pas une. */
    public static String glossaryTermOf(String cardId) {
        String prefix = GLOSSARY_COURSE + ":";
        return cardId != null && cardId.startsWith(prefix) && cardId.length() > prefix.length()
                ? cardId.substring(prefix.length()) : null;
    }

    /** Carte générée à partir d'un point clé (story #59) ? */
    public boolean takeaway() {
        return id != null && id.startsWith(courseId + ":" + TAKEAWAY_PREFIX);
    }

    /** Carte en service (non retirée) ? */
    public boolean active() {
        return retiredAt == null;
    }

    /** Même carte, retirée à {@code at}. */
    public Flashcard retired(Instant at) {
        return new Flashcard(id, courseId, questionId, position, frontText, backText, explanationText, at);
    }

    /** Carte rédigée (et non tirée d'une question d'examen) ? */
    public boolean authored() {
        return questionId == null;
    }
}
