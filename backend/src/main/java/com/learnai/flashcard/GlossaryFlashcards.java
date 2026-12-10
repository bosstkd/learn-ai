package com.learnai.flashcard;

import com.learnai.glossary.Glossary;
import com.learnai.glossary.GlossaryCatalog;
import com.learnai.glossary.GlossaryTermNotFoundException;
import com.learnai.i18n.LocalizedText;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * Story #60 : flashcards PERSONNELLES tirées du glossaire. Un apprenant ajoute un terme en un clic
 * ({@link #add}, idempotent) ; la carte n'est pas stockée dans {@code flashcards} (contenu commun) mais construite à
 * la lecture depuis le glossaire ({@link #cardOf}) : id {@link Flashcard#glossaryIdOf} {@code glossary:<termId>},
 * cours fictif {@link Flashcard#GLOSSARY_COURSE}. Elle entre dans le paquet de l'apprenant QUELLE QUE SOIT la
 * roadmap (aucun cours à valider), suit SM-2 et le plafond de nouvelles cartes comme les autres. Recto = terme
 * anglais ; verso = définition ANGLAISE (vocabulaire anglais, dans toutes les langues) ; explication = équivalent
 * français (+ définition française en français).
 */
@Component
public class GlossaryFlashcards {

    private final GlossaryCatalog catalog;
    private final MongoTemplate mongo;
    private final Clock clock;

    public GlossaryFlashcards(GlossaryCatalog catalog, MongoTemplate mongo, Clock clock) {
        this.catalog = catalog;
        this.mongo = mongo;
        this.clock = clock;
    }

    /** Résultat d'un ajout : {@code added} faux si le terme était déjà dans les flashcards de l'apprenant. */
    public record Added(String termId, String cardId, boolean added, Instant addedAt) {
    }

    /** Story #145 : résultat d'un retrait : {@code removed} faux si le terme n'était pas dans ses flashcards. */
    public record Removed(String termId, String cardId, boolean removed) {
    }

    /**
     * Story #145 : retire le terme {@code termId} (id du terme, même disparu du glossaire) des flashcards de
     * l'apprenant (1 suppression, idempotent). L'état de révision SM-2 de la carte est GARDÉ (comme une carte
     * retirée) : ajouter de nouveau le terme reprend la révision où elle en était.
     */
    public Removed remove(String userId, String termId) {
        String id = termId == null ? "" : termId.strip();
        if (id.isEmpty()) {
            throw new GlossaryTermNotFoundException();
        }
        boolean removed = mongo.remove(Query.query(Criteria.where("_id").is(GlossaryFlashcard.key(userId, id))),
                GlossaryFlashcard.class).getDeletedCount() > 0;
        if (!removed) { // forme anglaise plutôt que l'id ?
            Optional<Glossary.Entry> entry = catalog.glossary().find(id);
            if (entry.isEmpty()) {
                throw new GlossaryTermNotFoundException();
            }
            id = entry.get().id();
            removed = mongo.remove(Query.query(Criteria.where("_id").is(GlossaryFlashcard.key(userId, id))),
                    GlossaryFlashcard.class).getDeletedCount() > 0;
        }
        return new Removed(id, Flashcard.glossaryIdOf(id), removed);
    }

    /** Termes ajoutés par l'apprenant ({@code GET /api/glossary/flashcards}). */
    public record Terms(List<String> termIds) {
    }

    /**
     * Ajoute le terme {@code term} (id ou forme anglaise) aux flashcards de l'apprenant : 1 upsert atomique
     * ({@code $setOnInsert}), sans doublon même en cas de clics simultanés.
     *
     * @throws GlossaryTermNotFoundException terme inconnu (404)
     */
    public Added add(String userId, String term) {
        Glossary.Entry entry = catalog.glossary().find(term).orElseThrow(GlossaryTermNotFoundException::new);
        Instant now = clock.instant();
        String key = GlossaryFlashcard.key(userId, entry.id());
        Query query = Query.query(Criteria.where("_id").is(key));
        Update insert = new Update().setOnInsert("userId", userId).setOnInsert("termId", entry.id())
                .setOnInsert("addedAt", now);
        GlossaryFlashcard before;
        try {
            before = mongo.findAndModify(query, insert, FindAndModifyOptions.options().upsert(true).returnNew(false),
                    GlossaryFlashcard.class);
        } catch (org.springframework.dao.DuplicateKeyException e) { // ajout simultané : l'autre a gagné
            before = mongo.findById(key, GlossaryFlashcard.class);
        }
        return new Added(entry.id(), Flashcard.glossaryIdOf(entry.id()), before == null,
                before == null ? now : before.addedAt());
    }

    /** Ids des termes ajoutés par l'apprenant (1 requête), dans l'ordre d'ajout. */
    public List<String> termIds(String userId) {
        return added(userId).stream().map(GlossaryFlashcard::termId).toList();
    }

    /** Cartes de l'apprenant (1 requête), dans l'ordre d'ajout ; termes disparus du glossaire ignorés. */
    public List<Flashcard> cardsOf(String userId) {
        Map<String, Glossary.Entry> byId = entries();
        List<Flashcard> cards = new ArrayList<>();
        for (GlossaryFlashcard g : added(userId)) {
            Glossary.Entry e = byId.get(g.termId());
            if (e != null) {
                cards.add(cardOf(e, cards.size()));
            }
        }
        return cards;
    }

    /** Carte {@code cardId} si l'apprenant a ajouté ce terme (1 lecture). */
    public Optional<Flashcard> card(String userId, String cardId) {
        String termId = Flashcard.glossaryTermOf(cardId);
        if (termId == null || mongo.findById(GlossaryFlashcard.key(userId, termId), GlossaryFlashcard.class) == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(entries().get(termId)).map(e -> cardOf(e, 0));
    }

    /** Ids de toutes les cartes possibles du glossaire (cartes « connues » des copies de secours). */
    public List<String> allCardIds() {
        return catalog.glossary().entries().stream().map(e -> Flashcard.glossaryIdOf(e.id())).toList();
    }

    /** Carte d'un terme (pur). */
    static Flashcard cardOf(Glossary.Entry e, int position) {
        String definition = e.definition().en();
        String french = e.frenchTerm();
        String frDefinition = e.definition().fr();
        LocalizedText explanation = LocalizedText.of("French equivalent: " + french + ".",
                "Équivalent français : " + french + "." + (frDefinition == null ? "" : " " + frDefinition));
        return new Flashcard(Flashcard.glossaryIdOf(e.id()), Flashcard.GLOSSARY_COURSE, null, position,
                LocalizedText.of(e.term(), e.term()), LocalizedText.of(definition, definition), explanation, null);
    }

    private List<GlossaryFlashcard> added(String userId) {
        return mongo.find(Query.query(Criteria.where("userId").is(userId)), GlossaryFlashcard.class).stream()
                .sorted(Comparator.comparing(GlossaryFlashcard::addedAt, Comparator.nullsFirst(Comparator.naturalOrder()))
                        .thenComparing(GlossaryFlashcard::termId))
                .toList();
    }

    private Map<String, Glossary.Entry> entries() {
        return catalog.glossary().entries().stream().collect(Collectors.toMap(Glossary.Entry::id, Function.identity()));
    }
}
