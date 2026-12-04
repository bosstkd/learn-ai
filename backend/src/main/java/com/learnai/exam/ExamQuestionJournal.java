package com.learnai.exam;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Inscription des versions des questions d'examen au journal {@link ExamQuestionRevision} EN CONTINU (story #102),
 * et plus seulement au démarrage :
 * <ul>
 *   <li>{@link #record} : chaque enregistrement fait par l'interface d'administration ({@link ExamAdminService})
 *   inscrit la version AVANT de l'écrire => toutes les versions intermédiaires sont tracées ;</li>
 *   <li>story #103 : modification faite avec l'outil mongosh {@code scripts/mongosh/learnai-exam-edit.js} : l'outil
 *   dépose, dans la MÊME commande que la modification, la version d'avant et celle d'après dans la file
 *   {@link #DIRECT_EDITS} ; {@link #sweep} les inscrit TOUTES, dans l'ordre (aucune version intermédiaire perdue,
 *   sans replica set ni flux de changements) puis vide la file ;</li>
 *   <li>{@link #sweep} (planifié, {@code EXAM_JOURNAL_SWEEP_INTERVAL}, PT10S) : filet pour une modification directe
 *   SANS l'outil (updateOne brut) : inscrite au plus après cet intervalle (deux dans le même intervalle : seule la
 *   dernière est vue).</li>
 * </ul>
 * Inscription idempotente ({@code _id} = question + empreinte ; doublon concurrent ignoré). Une version nouvellement
 * inscrite par {@link #sweep} publie {@link ExamBankChanged} (les flashcards suivent).
 */
@Component
public class ExamQuestionJournal {

    private static final Logger log = LoggerFactory.getLogger(ExamQuestionJournal.class);

    /** File des modifications faites avec l'outil mongosh (story #103) : {@code {questionKey, before, after, editedAt}}. */
    public static final String DIRECT_EDITS = "exam_question_direct_edits";

    private final ExamQuestionRepository questions;
    private final ExamQuestionRevisionRepository revisions;
    private final Clock clock;
    private final MongoTemplate mongo;
    private final ApplicationEventPublisher events;

    public ExamQuestionJournal(ExamQuestionRepository questions, ExamQuestionRevisionRepository revisions,
                               Clock clock) {
        this(questions, revisions, clock, null, event -> { });
    }

    @Autowired
    public ExamQuestionJournal(ExamQuestionRepository questions, ExamQuestionRevisionRepository revisions,
                               Clock clock, MongoTemplate mongo, ApplicationEventPublisher events) {
        this.questions = questions;
        this.revisions = revisions;
        this.clock = clock;
        this.mongo = mongo;
        this.events = events;
    }

    /** Provenance d'une version en base : importée d'un fichier telle quelle, sinon modifiée/saisie en base. */
    public static ExamQuestionRevision.Origin originOf(ExamQuestion q) {
        return q.sourceSha256() != null && !q.editedInDatabase()
                ? ExamQuestionRevision.Origin.FILE : ExamQuestionRevision.Origin.DATABASE;
    }

    /** Inscrit la version {@code q} si elle ne l'est pas encore ; vrai si elle vient d'être inscrite. */
    public boolean record(ExamQuestion q, ExamQuestionRevision.Origin origin) {
        return record(q, origin, clock.instant());
    }

    private boolean record(ExamQuestion q, ExamQuestionRevision.Origin origin, Instant at) {
        String id = ExamQuestionRevision.idOf(q.id(), q.fingerprint());
        if (revisions.existsById(id)) {
            return false;
        }
        try {
            revisions.insert(ExamQuestionRevision.of(q, origin, at));
            return true;
        } catch (DuplicateKeyException concurrent) {
            return false;
        }
    }

    /**
     * Versions de la banque modifiées ou saisies en base qui ne sont pas au journal (calcul pur), triées par clé.
     */
    public static List<ExamQuestionRevision> untraced(Collection<ExamQuestion> bank, Set<String> journaledIds,
                                                      Instant now) {
        return bank.stream()
                .filter(q -> q.editedInDatabase() || q.sourceSha256() == null)
                .filter(q -> !journaledIds.contains(ExamQuestionRevision.idOf(q.id(), q.fingerprint())))
                .sorted(Comparator.comparing(ExamQuestion::id))
                .map(q -> ExamQuestionRevision.of(q, ExamQuestionRevision.Origin.DATABASE, now))
                .toList();
    }

    /** Inscrit les versions modifiées directement en base depuis le dernier passage ; renvoie leur nombre. */
    @Scheduled(initialDelayString = "${app.exams.journal-sweep-interval:PT10S}",
            fixedDelayString = "${app.exams.journal-sweep-interval:PT10S}")
    public synchronized int sweep() {
        Set<String> changedCourses = new TreeSet<>();
        int recorded = drainDirectEdits(changedCourses);
        recorded += sweepUntraced(changedCourses);
        if (recorded > 0) {
            log.info("Exam question journal: {} version(s) edited directly in the database recorded", recorded);
            events.publishEvent(new ExamBankChanged(Set.copyOf(changedCourses)));
        }
        return recorded;
    }

    /**
     * Inscrit, dans l'ordre de la file, les versions d'avant et d'après de chaque modification faite avec l'outil
     * mongosh, datées de la modification, puis retire l'entrée de la file (une entrée illisible est laissée, WARN).
     */
    int drainDirectEdits(Set<String> changedCourses) {
        if (mongo == null) {
            return 0;
        }
        int recorded = 0;
        Query all = new Query().with(Sort.by("editedAt", "_id"));
        for (Document entry : mongo.find(all, Document.class, DIRECT_EDITS)) {
            try {
                Instant at = entry.get("editedAt") instanceof Date d ? d.toInstant() : clock.instant();
                for (String side : List.of("before", "after")) {
                    if (entry.get(side) instanceof Document raw) {
                        ExamQuestion q = mongo.getConverter().read(ExamQuestion.class, raw);
                        if (record(q, "before".equals(side) ? originOf(q) : ExamQuestionRevision.Origin.DATABASE,
                                at)) {
                            recorded++;
                            changedCourses.add(q.courseId());
                        }
                    }
                }
                mongo.remove(Query.query(Criteria.where("_id").is(entry.get("_id"))), DIRECT_EDITS);
            } catch (RuntimeException unreadable) {
                log.warn("Exam question journal: unreadable direct edit {} left in {}: {}", entry.get("_id"),
                        DIRECT_EDITS, unreadable.getMessage());
            }
        }
        return recorded;
    }

    private int sweepUntraced(Set<String> changedCourses) {
        List<ExamQuestion> edited = questions.findAll().stream()
                .filter(q -> q.editedInDatabase() || q.sourceSha256() == null).toList();
        if (edited.isEmpty()) {
            return 0;
        }
        Set<String> journaled = new HashSet<>();
        revisions.findAllById(edited.stream().map(q -> ExamQuestionRevision.idOf(q.id(), q.fingerprint())).toList())
                .forEach(r -> journaled.add(r.id()));
        int recorded = 0;
        for (ExamQuestionRevision revision : untraced(edited, journaled, clock.instant())) {
            try {
                revisions.insert(revision);
                recorded++;
                changedCourses.add(revision.courseId());
            } catch (DuplicateKeyException concurrent) {
                // inscrite entre-temps (autre instance, interface d'administration)
            }
        }
        return recorded;
    }
}
