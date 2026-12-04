package com.learnai.exam;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Inscription des versions des questions d'examen au journal {@link ExamQuestionRevision} EN CONTINU (story #102),
 * et plus seulement au démarrage :
 * <ul>
 *   <li>{@link #record} : chaque enregistrement fait par l'interface d'administration ({@link ExamAdminService})
 *   inscrit la version AVANT de l'écrire => toutes les versions intermédiaires sont tracées ;</li>
 *   <li>{@link #sweep} (planifié, {@code EXAM_JOURNAL_SWEEP_INTERVAL}, PT1M) : une modification faite DIRECTEMENT
 *   en base (mongosh) est inscrite au plus après cet intervalle (deux modifications directes dans le même intervalle :
 *   seule la dernière est vue ; MongoDB sans replica set n'offre pas de flux de changements).</li>
 * </ul>
 * Inscription idempotente ({@code _id} = question + empreinte ; doublon concurrent ignoré).
 */
@Component
public class ExamQuestionJournal {

    private static final Logger log = LoggerFactory.getLogger(ExamQuestionJournal.class);

    private final ExamQuestionRepository questions;
    private final ExamQuestionRevisionRepository revisions;
    private final Clock clock;

    public ExamQuestionJournal(ExamQuestionRepository questions, ExamQuestionRevisionRepository revisions,
                               Clock clock) {
        this.questions = questions;
        this.revisions = revisions;
        this.clock = clock;
    }

    /** Provenance d'une version en base : importée d'un fichier telle quelle, sinon modifiée/saisie en base. */
    public static ExamQuestionRevision.Origin originOf(ExamQuestion q) {
        return q.sourceSha256() != null && !q.editedInDatabase()
                ? ExamQuestionRevision.Origin.FILE : ExamQuestionRevision.Origin.DATABASE;
    }

    /** Inscrit la version {@code q} si elle ne l'est pas encore ; vrai si elle vient d'être inscrite. */
    public boolean record(ExamQuestion q, ExamQuestionRevision.Origin origin) {
        String id = ExamQuestionRevision.idOf(q.id(), q.fingerprint());
        if (revisions.existsById(id)) {
            return false;
        }
        try {
            revisions.insert(ExamQuestionRevision.of(q, origin, clock.instant()));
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
    @Scheduled(initialDelayString = "${app.exams.journal-sweep-interval:PT1M}",
            fixedDelayString = "${app.exams.journal-sweep-interval:PT1M}")
    public int sweep() {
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
            } catch (DuplicateKeyException concurrent) {
                // inscrite entre-temps (autre instance, interface d'administration)
            }
        }
        if (recorded > 0) {
            log.info("Exam question journal: {} version(s) edited directly in the database recorded", recorded);
        }
        return recorded;
    }
}
