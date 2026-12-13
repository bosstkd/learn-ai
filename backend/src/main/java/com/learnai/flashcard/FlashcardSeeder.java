package com.learnai.flashcard;

import com.learnai.exam.ExamBank;
import com.learnai.exam.ExamDefinition;
import com.learnai.exam.RecallBank;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * Story #103 : rechargé aussi à chaque {@code ExamBankChanged} ({@link #onExamBankChanged}) : une question modifiée
 * depuis l'écran Admin met sa flashcard à jour aussitôt.
 * Écrit au démarrage les flashcards de chaque cours dans {@code flashcards} : une carte par question de la banque
 * de son examen EN BASE ({@link ExamBank}, story #99 : après {@code ExamBankSeeder}, une question modifiée en base
 * modifie sa carte), puis les cartes rédigées du cours ({@link AuthoredFlashcards}), puis (story #110) une carte
 * par question de sa banque de RAPPEL ({@link RecallBank}, {@link #recallCardsOf}), puis (story #59) une carte
 * par POINT CLÉ de ses sections ({@link KeyTakeawayFlashcards}), puis les cartes saisies en ligne. Idempotent :
 * seules les cartes nouvelles, modifiées ou remises en service sont écrites. Story #98 :
 * <ul>
 *   <li>carte RENOMMÉE ({@link FlashcardRenames} : ancien identifiant déclaré dans {@code formerIds} de la
 *   question, ou même recto dans le même cours) : les états de révision de l'ancienne carte sont transférés à la
 *   nouvelle AVANT son écriture ({@link #moveStates}) : l'historique de l'apprenant est conservé ;</li>
 *   <li>carte disparue du catalogue : RETIRÉE ({@code retiredAt}), jamais supprimée tout de suite : une instance
 *   plus ancienne qui redémarre pendant un déploiement progressif retire les cartes qu'elle ne connaît pas sans
 *   rien effacer ; la version suivante les remet en service, états intacts ;</li>
 *   <li>purge CIBLÉE : seules les cartes retirées depuis plus de {@code app.flashcards.retired-retention} sont
 *   supprimées, avec leurs états (requête sur l'index {@code ix_flashcard_review_states_card}) ; plus de
 *   parcours de toute la collection des états.</li>
 * </ul>
 * Story #100 :
 * <ul>
 *   <li>déploiement progressif depuis une version ANTÉRIEURE à la story #98 (qui supprime cartes et états
 *   inconnus à son redémarrage) : les états ont une copie de secours ({@link FlashcardStateBackups}) que cette
 *   version rétablit à chaque chargement ; {@link #repair} (périodique, {@code FLASHCARDS_REPAIR_INTERVAL})
 *   recharge dès que des cartes ont disparu de la collection (cette version ne supprime jamais une carte avant le
 *   délai de conservation) ;</li>
 *   <li>renommage NON déclaré ({@link FlashcardRenames#undeclared}) : une carte révisée disparaît pendant qu'une
 *   carte nouvelle apparaît dans le même cours sans correspondance => ERROR dans le journal (historique encore
 *   récupérable pendant le délai de conservation en déclarant {@code formerIds}).</li>
 * </ul>
 */
@Component
@Order(7)
public class FlashcardSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(FlashcardSeeder.class);

    private final ExamBank exams;
    private final AuthoredFlashcards authored;
    private final RecallBank recall;
    private final FlashcardRepository repository;
    private final MongoTemplate mongo;
    private final Clock clock;
    private final Duration retiredRetention;
    private final FlashcardStateBackups backups;
    private final OnlineFlashcards online;
    private final KeyTakeawayFlashcards takeaways;
    /** Nombre de cartes (retirées comprises) laissées par le dernier chargement ; -1 avant le premier. */
    private volatile long cardsAfterLoad = -1;
    /** Renommages non déclarés détectés par le dernier chargement. */
    private volatile List<FlashcardRenames.Undeclared> lastUndeclared = List.of();

    public FlashcardSeeder(ExamBank exams, AuthoredFlashcards authored, FlashcardRepository repository,
                           MongoTemplate mongo, Clock clock, Duration retiredRetention) {
        this(exams, authored, repository, mongo, clock, retiredRetention, new FlashcardStateBackups(mongo));
    }

    /** Sans banque de rappel. */
    public FlashcardSeeder(ExamBank exams, AuthoredFlashcards authored, FlashcardRepository repository,
                           MongoTemplate mongo, Clock clock, Duration retiredRetention,
                           FlashcardStateBackups backups) {
        this(exams, authored, RecallBank.none(), repository, mongo, clock, retiredRetention, backups);
    }

    /** Sans cartes saisies en ligne. */
    public FlashcardSeeder(ExamBank exams, AuthoredFlashcards authored, RecallBank recall,
                           FlashcardRepository repository, MongoTemplate mongo, Clock clock, Duration retiredRetention,
                           FlashcardStateBackups backups) {
        this(exams, authored, recall, repository, mongo, clock, retiredRetention, backups, OnlineFlashcards.none());
    }

    /** Sans cartes de points clés (story #59). */
    public FlashcardSeeder(ExamBank exams, AuthoredFlashcards authored, RecallBank recall,
                           FlashcardRepository repository, MongoTemplate mongo, Clock clock, Duration retiredRetention,
                           FlashcardStateBackups backups, OnlineFlashcards online) {
        this(exams, authored, recall, repository, mongo, clock, retiredRetention, backups, online,
                KeyTakeawayFlashcards.none());
    }

    private GlossaryFlashcards glossaryCards;

    /** Story #60 : cartes du glossaire connues des copies de secours (facultatif : absent dans les tests unitaires). */
    @Autowired(required = false)
    public void setGlossaryCards(GlossaryFlashcards glossaryCards) {
        this.glossaryCards = glossaryCards;
    }

    @Autowired
    public FlashcardSeeder(ExamBank exams, AuthoredFlashcards authored, RecallBank recall,
                           FlashcardRepository repository, MongoTemplate mongo, Clock clock,
                           @Value("${app.flashcards.retired-retention:P30D}") Duration retiredRetention,
                           FlashcardStateBackups backups, OnlineFlashcards online, KeyTakeawayFlashcards takeaways) {
        this.online = online;
        this.takeaways = takeaways;
        if (retiredRetention.isNegative()) {
            throw new IllegalArgumentException("app.flashcards.retired-retention (FLASHCARDS_RETIRED_RETENTION) "
                    + "must not be negative.");
        }
        this.exams = exams;
        this.authored = authored;
        this.recall = recall;
        this.repository = repository;
        this.mongo = mongo;
        this.clock = clock;
        this.retiredRetention = retiredRetention;
        this.backups = backups;
    }

    @Override
    public void run(ApplicationArguments args) {
        load();
    }

    /**
     * Réparation périodique (story #100) : si la collection contient MOINS de cartes qu'après le dernier
     * chargement, une instance d'une version antérieure à la story #98 les a supprimées (avec des états de
     * révision) : rechargement complet ({@link #load}, qui rétablit aussi les états). 1 comptage sinon.
     *
     * @return true si un rechargement a eu lieu
     */
    @Scheduled(initialDelayString = "${app.flashcards.repair-interval:PT5M}",
            fixedDelayString = "${app.flashcards.repair-interval:PT5M}")
    public boolean repair() {
        long expected = cardsAfterLoad;
        if (expected < 0 || mongo.count(new Query(), Flashcard.class) >= expected) {
            return false;
        }
        log.warn("Flashcards: {} card(s) missing (deleted by an instance of an older version?): reloading.",
                expected - mongo.count(new Query(), Flashcard.class));
        load();
        return true;
    }

    /**
     * Story #103 : la banque d'examen EN BASE a changé (écran Admin, modification directe constatée par le journal,
     * import) : les flashcards suivent aussitôt (chargement complet, idempotent : seules les cartes changées sont
     * écrites). Ignoré avant le premier chargement (le démarrage s'en charge).
     */
    @org.springframework.context.event.EventListener
    public void onExamBankChanged(com.learnai.exam.ExamBankChanged event) {
        if (cardsAfterLoad < 0) {
            return;
        }
        log.info("Flashcards: exam bank changed ({}), reloading the cards.", event.courseIds());
        load();
    }

    /** Renommages non déclarés détectés par le dernier chargement (vide sinon). */
    public List<FlashcardRenames.Undeclared> lastUndeclaredRenames() {
        return lastUndeclared;
    }

    /** Synchronise la collection avec le catalogue ; renvoie le nombre de cartes écrites ou retirées. */
    public synchronized int load() {
        List<ExamDefinition> catalog = exams.all().values().stream()
                .sorted(Comparator.comparing(ExamDefinition::courseId)).toList();
        Map<String, List<OnlineFlashcard>> onlineCards = online.byCourse();
        Map<String, List<com.learnai.course.CourseSection>> sections = takeaways.sectionsByCourse();
        List<Flashcard> wanted = catalog.stream()
                .flatMap(exam -> {
                    List<Flashcard> cards = new ArrayList<>(cardsOf(exam));
                    cards.addAll(authored.cardsOf(exam.courseId(), cards.size()));
                    cards.addAll(recallCardsOf(exam.courseId(), recall.find(exam.courseId()), cards.size()));
                    // Story #59 : une carte par point clé des sections du cours.
                    cards.addAll(KeyTakeawayFlashcards.cardsOf(exam.courseId(),
                            sections.getOrDefault(exam.courseId(), List.of()), cards.size()));
                    // Story #30 : cartes saisies en ligne (cours qui a un examen seulement, comme les autres).
                    cards.addAll(OnlineFlashcards.cardsOf(onlineCards.getOrDefault(exam.courseId(), List.of()),
                            cards.size()));
                    return cards.stream();
                }).toList();
        Map<String, List<String>> declared = new HashMap<>();
        catalog.forEach(exam -> declared.putAll(declaredFormerIds(exam)));
        Map<String, Flashcard> existing = new HashMap<>();
        repository.findAll().forEach(c -> existing.put(c.id(), c));
        Instant now = clock.instant();

        // Story #100 : états supprimés par une instance plus ancienne rétablis depuis leur copie de secours.
        Set<String> known = new java.util.HashSet<>(existing.keySet());
        wanted.forEach(c -> known.add(c.id()));
        declared.values().forEach(known::addAll);
        if (glossaryCards != null) { // story #60 : cartes personnelles du glossaire
            known.addAll(glossaryCards.allCardIds());
        }
        FlashcardStateBackups.Result restored = backups.reconcile(known, now.minus(retiredRetention));
        if (restored.restored() > 0) {
            log.warn("Flashcards: {} review state(s) deleted by an instance of an older version restored from "
                    + "their backup.", restored.restored());
        }

        Map<String, String> renames = FlashcardRenames.detect(wanted, existing.values(), declared);
        long moved = 0;
        for (Map.Entry<String, String> rename : renames.entrySet()) {
            moved += moveStates(rename.getValue(), rename.getKey());
        }
        List<Flashcard> changed = wanted.stream().filter(c -> !c.equals(existing.get(c.id()))).toList();
        if (!changed.isEmpty()) {
            repository.saveAll(changed);
        }
        Set<String> wantedIds = wanted.stream().map(Flashcard::id).collect(Collectors.toSet());
        List<String> retired = existing.values().stream()
                .filter(c -> c.active() && !wantedIds.contains(c.id())).map(Flashcard::id).toList();
        if (!retired.isEmpty()) {
            mongo.updateMulti(Query.query(Criteria.where("_id").in(retired).and("retiredAt").is(null)),
                    Update.update("retiredAt", now), Flashcard.class);
        }
        lastUndeclared = FlashcardRenames.undeclared(wanted, existing.values(), renames).stream()
                .filter(u -> mongo.exists(Query.query(Criteria.where("cardId").in(u.goneCardIds())),
                        ReviewState.class))
                .toList();
        lastUndeclared.forEach(u -> log.error("Flashcards: possible UNDECLARED rename in course {}: reviewed card(s) "
                + "{} disappeared while new card(s) {} appeared. Their review history is kept for {} : declare the "
                + "former id in \"formerIds\" of the renamed exam question to transfer it.", u.courseId(),
                u.goneCardIds(), u.newCardIds(), retiredRetention));
        int purged = purgeRetired(now.minus(retiredRetention), wantedIds);
        cardsAfterLoad = mongo.count(new Query(), Flashcard.class);
        log.info("Flashcards: {} cards, {} written, {} retired, {} renamed ({} review state(s) moved), "
                        + "{} retired card(s) purged", wanted.size(), changed.size(), retired.size(), renames.size(),
                moved, purged);
        return changed.size() + retired.size();
    }

    /** Anciens identifiants DE CARTE déclarés par les questions d'un examen ({@code formerIds}, pur). */
    static Map<String, List<String>> declaredFormerIds(ExamDefinition exam) {
        Map<String, List<String>> declared = new HashMap<>();
        for (ExamDefinition.Question q : exam.questions()) {
            if (!q.formerIds().isEmpty()) {
                declared.put(Flashcard.idOf(exam.courseId(), q.id()),
                        q.formerIds().stream().map(old -> Flashcard.idOf(exam.courseId(), old)).toList());
            }
        }
        return declared;
    }

    /**
     * Transfère les états de révision de la carte {@code fromCardId} à {@code toCardId} (lecture indexée par
     * {@code cardId}) : copie sous la nouvelle clé (un état déjà présent pour la nouvelle carte est gardé) puis
     * suppression de l'ancien. Idempotent. Renvoie le nombre d'états transférés.
     */
    long moveStates(String fromCardId, String toCardId) {
        List<ReviewState> states = mongo.find(Query.query(Criteria.where("cardId").is(fromCardId)),
                ReviewState.class);
        long moved = 0;
        for (ReviewState s : states) {
            ReviewState copy = new ReviewState(ReviewState.key(s.userId(), toCardId), s.userId(), toCardId,
                    s.courseId(), s.repetitions(), s.intervalDays(), s.easeFactor(), s.dueAt(), s.lastReviewedAt(),
                    s.lastRating(), s.reviews(), s.introducedAt(), s.repeatUntil());
            try {
                mongo.insert(copy);
                backups.save(copy);
                moved++;
            } catch (DuplicateKeyException e) {
                // l'apprenant a déjà révisé la nouvelle carte : son état le plus récent est gardé
            }
            mongo.remove(Query.query(Criteria.where("_id").is(s.id())), ReviewState.class);
            backups.remove(s.id());
        }
        return moved;
    }

    /**
     * Supprime les cartes retirées avant {@code cutoff} (suppression conditionnelle : une carte remise en service
     * entre-temps est gardée) puis les états de révision qui les visent. Renvoie le nombre de cartes supprimées.
     */
    int purgeRetired(Instant cutoff, Set<String> wantedIds) {
        List<Flashcard> expired = mongo.find(Query.query(Criteria.where("retiredAt").lte(cutoff)), Flashcard.class);
        int purged = 0;
        for (Flashcard card : expired) {
            if (wantedIds.contains(card.id())) {
                continue; // remise en service par ce chargement
            }
            long deleted = mongo.remove(Query.query(Criteria.where("_id").is(card.id()).and("retiredAt")
                    .lte(cutoff)), Flashcard.class).getDeletedCount();
            if (deleted == 1) {
                mongo.remove(Query.query(Criteria.where("cardId").is(card.id())), ReviewState.class);
                backups.removeByCard(card.id());
                purged++;
            }
        }
        return purged;
    }

    /**
     * Cartes d'un examen (calcul pur) : recto = énoncé, verso = libellé de la bonne option ou première réponse
     * acceptée, explication = celle de la question.
     */
    /**
     * Cartes des questions de RAPPEL d'un cours (pur, story #110) : {@code courseId:recall-<id>}, questionId null
     * (indépendantes de l'examen), recto = énoncé, verso = bonne réponse, positions à partir de {@code first}.
     */
    public static List<Flashcard> recallCardsOf(String courseId, List<ExamDefinition.Question> questions, int first) {
        List<Flashcard> cards = new ArrayList<>();
        int position = first;
        for (ExamDefinition.Question q : questions) {
            cards.add(new Flashcard(Flashcard.recallIdOf(courseId, q.id()), courseId, null, position++,
                    q.promptText(), back(q), q.explanationText(), null));
        }
        return cards;
    }

    /** Verso par langue (story #128) : première réponse acceptée de chaque langue, ou libellé de la bonne option. */
    private static com.learnai.i18n.LocalizedText back(ExamDefinition.Question q) {
        if (q.isShortAnswer()) {
            com.learnai.i18n.LocalizedList accepted = q.acceptedAnswersText();
            List<String> fr = accepted.get(com.learnai.i18n.ContentLanguage.FR);
            return com.learnai.i18n.LocalizedText.of(q.acceptedAnswers().get(0), fr == null ? null : fr.get(0));
        }
        com.learnai.i18n.LocalizedText label = q.optionLabel(q.correctOptionId());
        if (label == null) {
            throw new java.util.NoSuchElementException("No correct option for question " + q.id());
        }
        return label;
    }

    public static List<Flashcard> cardsOf(ExamDefinition exam) {
        List<Flashcard> cards = new ArrayList<>();
        int position = 0;
        for (ExamDefinition.Question q : exam.questions()) {
            cards.add(new Flashcard(Flashcard.idOf(exam.courseId(), q.id()), exam.courseId(), q.id(), position++,
                    q.promptText(), back(q), q.explanationText(), null));
        }
        return cards;
    }
}
