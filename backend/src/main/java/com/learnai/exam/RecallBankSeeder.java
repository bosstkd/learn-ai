package com.learnai.exam;

import com.learnai.exam.ExamDefinition.Question;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

/**
 * Story #111 : IMPORT des fichiers de rappel livrés ({@link RecallFiles}) dans la banque EN BASE
 * ({@link RecallBankEntry}) au démarrage (@Order(6), avant les flashcards @Order(7)). LA BASE FAIT FOI pour une banque
 * modifiée en ligne. Règles par cours ({@link #plan}, pur) :
 * <ul>
 *   <li>pas encore en base => version du fichier ;</li>
 *   <li>en base, non modifiée en ligne, fichier différent => remplacée par le fichier ;</li>
 *   <li>modifiée en ligne, fichier = contenu en base => redevient « version du fichier » (correction reportée) ;</li>
 *   <li>modifiée en ligne, fichier changé depuis sa version de référence => GARDÉE, version du fichier notée en
 *   attente ({@code pendingFileFingerprint}, WARN ; reprise depuis l'administration, {@link #revertToFile}) ;</li>
 *   <li>fichier retiré => banque supprimée, sauf si modifiée en ligne.</li>
 * </ul>
 * Toute version remplacée ou installée est inscrite au JOURNAL ({@link RecallBankRevision}) AVANT l'écriture ;
 * une écriture publie {@link ExamBankChanged} (flashcards de rappel rechargées, relecture en ligne oubliée).
 */
@Component
@Order(6)
public class RecallBankSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(RecallBankSeeder.class);

    /** Action décidée pour un cours. */
    public enum Action { NOTHING, WRITE, DELETE }

    /** Décision pour un cours : {@code write} = nouvelle version (WRITE), {@code journal} = versions à inscrire. */
    public record Step(Action action, RecallBankEntry write, List<RecallBankEntry> journal) {
        static Step nothing() {
            return new Step(Action.NOTHING, null, List.of());
        }
    }

    private final RecallFiles files;
    private final RecallBankRepository banks;
    private final RecallBankRevisionRepository revisions;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    public RecallBankSeeder(RecallFiles files, RecallBankRepository banks, RecallBankRevisionRepository revisions,
                            Clock clock, ApplicationEventPublisher events) {
        this.files = files;
        this.banks = banks;
        this.revisions = revisions;
        this.clock = clock;
        this.events = events;
    }

    @Override
    public void run(ApplicationArguments args) {
        load();
    }

    /**
     * Décision pour un cours (pure) : {@code file} = questions livrées (null : pas de fichier), {@code existing} =
     * banque en base (null : absente).
     */
    public static Step plan(String courseId, List<Question> file, RecallBankEntry existing, Instant now) {
        if (file == null) {
            if (existing == null || existing.editedOnline()) {
                return Step.nothing();
            }
            return new Step(Action.DELETE, null, List.of(existing));
        }
        RecallBankEntry fromFile = RecallBankEntry.fromFile(courseId, file, now);
        if (existing == null) {
            return new Step(Action.WRITE, fromFile, List.of(fromFile));
        }
        if (!existing.editedOnline()) {
            return existing.fingerprint().equals(fromFile.fingerprint()) ? Step.nothing()
                    : new Step(Action.WRITE, fromFile, List.of(existing, fromFile));
        }
        if (existing.fingerprint().equals(fromFile.fingerprint())) {
            // La correction faite en ligne a été reportée dans le fichier : la banque suit de nouveau le fichier.
            return new Step(Action.WRITE, fromFile, List.of(existing));
        }
        if (fromFile.fingerprint().equals(existing.fileFingerprint())
                || fromFile.fingerprint().equals(existing.pendingFileFingerprint())) {
            return Step.nothing();
        }
        return new Step(Action.WRITE, existing.withPendingFile(fromFile.fingerprint()), List.of(existing, fromFile));
    }

    /** Importe tous les fichiers ; renvoie les cours dont la banque servie a changé. */
    public synchronized Set<String> load() {
        Instant now = clock.instant();
        Map<String, RecallBankEntry> existing = new HashMap<>();
        banks.findAll().forEach(e -> existing.put(e.courseId(), e));
        Set<String> courses = new TreeSet<>(files.all().keySet());
        courses.addAll(existing.keySet());
        Set<String> changed = new TreeSet<>();
        for (String courseId : courses) {
            RecallBankEntry current = existing.get(courseId);
            Step step = plan(courseId, files.has(courseId) ? files.find(courseId) : null, current, now);
            if (step.action() == Action.NOTHING) {
                continue;
            }
            step.journal().forEach(e -> journal(e, now, null));
            if (step.action() == Action.DELETE) {
                banks.deleteById(courseId);
                changed.add(courseId);
                continue;
            }
            banks.save(step.write());
            if (step.write().fileUpdatePending() && (current == null || !step.write().pendingFileFingerprint()
                    .equals(current.pendingFileFingerprint()))) {
                log.warn("Recall bank of course '{}' was edited online: the newer delivered file is NOT applied "
                        + "(the database prevails). Review it on the content administration screen (revert to the "
                        + "file, or copy the online version into recall/{}.json).", courseId, courseId);
            }
            if (current == null || !current.fingerprint().equals(step.write().fingerprint())) {
                changed.add(courseId);
            }
        }
        if (!changed.isEmpty()) {
            log.info("Recall banks imported from the delivered files: {}", changed);
            events.publishEvent(new ExamBankChanged(changed));
        }
        return changed;
    }

    /**
     * Rend la banque du cours EXACTEMENT au fichier livré (journalisé) ; supprimée s'il n'y a pas de fichier.
     *
     * @return vrai si la banque servie a changé
     */
    public synchronized boolean revertToFile(String courseId, String by) {
        Instant now = clock.instant();
        RecallBankEntry current = banks.findById(courseId).orElse(null);
        List<RecallBankEntry> journal = new ArrayList<>();
        if (current != null) {
            journal.add(current);
        }
        if (!files.has(courseId)) {
            journal.forEach(e -> journal(e, now, by));
            if (current == null) {
                return false;
            }
            banks.deleteById(courseId);
            events.publishEvent(new ExamBankChanged(Set.of(courseId)));
            return true;
        }
        RecallBankEntry fromFile = RecallBankEntry.fromFile(courseId, files.find(courseId), now);
        journal.add(fromFile);
        journal.forEach(e -> journal(e, now, by));
        banks.save(fromFile);
        boolean changed = current == null || !current.fingerprint().equals(fromFile.fingerprint());
        if (changed) {
            events.publishEvent(new ExamBankChanged(Set.of(courseId)));
        }
        return changed;
    }

    /** Inscrit la version {@code entry} au journal si elle n'y est pas (idempotent). */
    void journal(RecallBankEntry entry, Instant now, String by) {
        String id = RecallBankRevision.idOf(entry.courseId(), entry.fingerprint());
        if (revisions.existsById(id)) {
            return;
        }
        try {
            revisions.insert(RecallBankRevision.of(entry, now, by));
        } catch (DuplicateKeyException e) {
            // Inscrite en même temps par une autre instance : déjà au journal.
        }
    }
}
