package com.learnai.exam;

import com.learnai.roadmap.RoadmapCatalog;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * IMPORTE au démarrage les fichiers d'examen relus et validés par {@link ExamCatalog} dans la banque EN BASE
 * ({@code exam_questions}), qui fait foi ensuite (story #99 : la base n'est plus écrasée à chaque démarrage).
 * Règle par question ({@link #plan}, pur), d'après l'empreinte du fichier ({@link ExamQuestion#sourceSha256}) :
 * <ul>
 *   <li>nouvelle dans le fichier : insérée ;</li>
 *   <li>fichier inchangé depuis l'import : rien n'est écrit, même si la question a été MODIFIÉE en base ;</li>
 *   <li>fichier modifié (nouvelle version relue), question non modifiée en base : remplacée ;</li>
 *   <li>fichier modifié ET question modifiée en base (story #101) : contenu identique => correction ADOPTÉE par le
 *   fichier ; sinon FUSION à trois voies ({@link ExamQuestionMerge}) avec la version du fichier importée en dernier
 *   (journal) : les champs modifiés seulement en base sont gardés, un conflit est tranché pour le fichier relu (WARN) ;
 *   sans version de base connue : le fichier l'emporte (WARN) ; story #102 : chaque conflit est inscrit dans
 *   {@code exam_merge_conflicts} ({@link ExamMergeConflict}) pour l'ARBITRAGE d'un administrateur ;</li>
 *   <li>retirée du fichier : supprimée si elle venait d'un fichier ; une question SAISIE en base (sans empreinte)
 *   est gardée.</li>
 * </ul>
 * Story #101 : TRACE ({@link ExamQuestionRevision}, collection {@code exam_question_revisions}) : chaque version
 * importée d'un fichier et chaque version modifiée/saisie en base constatée au démarrage est inscrite une fois
 * (rien n'est perdu, même remplacé ou supprimé) ; les modifications en cours sont listées par l'endpoint
 * d'exploitation {@code /actuator/examedits} ({@link ExamEditsEndpoint}) pour être reportées dans les fichiers
 * relus ({@code scripts/course-review.py adopt}).
 * Les tirages ({@code exam_draws}) qui visaient une question supprimée deviennent périmés (409 à l'envoi).
 */
@Component
@Order(6)
public class ExamBankSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ExamBankSeeder.class);

    private final ExamCatalog catalog;
    private final ExamQuestionRepository repository;
    private final ExamQuestionRevisionRepository revisions;
    private final RoadmapCatalog structure;
    private final Clock clock;
    private final ExamMergeConflictRepository conflicts;
    private final org.springframework.context.ApplicationEventPublisher events;
    /** Story #114 : questions livrées retirées en ligne ({@code null} : aucune trace, tests). */
    private final ExamQuestionRemovalRepository removals;

    public ExamBankSeeder(ExamCatalog catalog, ExamQuestionRepository repository,
                          ExamQuestionRevisionRepository revisions, RoadmapCatalog structure, Clock clock,
                          ExamMergeConflictRepository conflicts) {
        this(catalog, repository, revisions, structure, clock, conflicts, event -> { }, null);
    }

    /** {@code events} (story #103) : {@link ExamBankChanged} publié après une écriture (flashcards). */
    @org.springframework.beans.factory.annotation.Autowired
    public ExamBankSeeder(ExamCatalog catalog, ExamQuestionRepository repository,
                          ExamQuestionRevisionRepository revisions, RoadmapCatalog structure, Clock clock,
                          ExamMergeConflictRepository conflicts,
                          org.springframework.context.ApplicationEventPublisher events,
                          ExamQuestionRemovalRepository removals) {
        this.removals = removals;
        this.events = events;
        this.conflicts = conflicts;
        this.catalog = catalog;
        this.repository = repository;
        this.revisions = revisions;
        this.structure = structure;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        load();
    }

    /** Dernier import décidé par {@link #load} ({@code null} avant le premier) : contrôle d'exploitation, tests. */
    private volatile Plan lastPlan;

    public Plan lastPlan() {
        return lastPlan;
    }

    /**
     * Écritures décidées par un import (pur). {@code mergedEdits} : question modifiée en base fusionnée sans conflit
     * avec la nouvelle version du fichier ; {@code adoptedEdits} : la nouvelle version du fichier reprend la
     * correction faite en base ; {@code overwrittenEdits} : identifiant -> champs de la base perdus au profit du
     * fichier (conflit, ou {@code *} sans version de base) ; {@code journal} : versions à inscrire au journal ;
     * {@code conflicts} (story #102) : conflits à soumettre à l'arbitrage d'un administrateur (champs réels perdus).
     */
    public record Plan(List<ExamQuestion> write, List<String> delete, List<String> keptEdits,
                       List<String> mergedEdits, List<String> adoptedEdits, Map<String, List<String>> overwrittenEdits,
                       List<ExamQuestionRevision> journal, List<ExamMergeConflict> conflicts,
                       List<String> keptRemovals, List<String> changedRemovals) {
    }

    /** Import sans journal (tests) : aucune version de base connue. */
    public static Plan plan(List<ExamQuestion> wanted, Map<String, ExamQuestion> existing) {
        return plan(wanted, existing, Map.of(), Instant.EPOCH);
    }

    /**
     * Décide l'import (pur) : {@code wanted} = questions des fichiers (avec leur empreinte), {@code existing} =
     * banque en base par identifiant, {@code journaled} = versions déjà inscrites au journal par identifiant de
     * version ({@link ExamQuestionRevision#idOf}) ; {@code now} = date des nouvelles inscriptions.
     */
    public static Plan plan(List<ExamQuestion> wanted, Map<String, ExamQuestion> existing,
                            Map<String, ExamQuestionRevision> journaled, Instant now) {
        return plan(wanted, existing, journaled, Map.of(), now);
    }

    /**
     * Story #114 : {@code removedOnline} = questions LIVRÉES retirées en ligne (identifiant -> empreinte de la version
     * du fichier retirée, {@link ExamQuestionRemoval}) : jamais réinsérées ; {@code keptRemovals} = fichier inchangé,
     * {@code changedRemovals} = le fichier en a une nouvelle version (signalée, non réinsérée).
     */
    public static Plan plan(List<ExamQuestion> wanted, Map<String, ExamQuestion> existing,
                            Map<String, ExamQuestionRevision> journaled, Map<String, String> removedOnline,
                            Instant now) {
        List<String> keptRemovals = new ArrayList<>();
        List<String> changedRemovals = new ArrayList<>();
        List<ExamQuestion> write = new ArrayList<>();
        List<String> keptEdits = new ArrayList<>();
        List<String> merged = new ArrayList<>();
        List<String> adopted = new ArrayList<>();
        Map<String, List<String>> overwritten = new LinkedHashMap<>();
        Map<String, ExamQuestionRevision> journal = new LinkedHashMap<>();
        List<ExamMergeConflict> conflicts = new ArrayList<>();
        for (ExamQuestion file : wanted) {
            ExamQuestion stored = existing.get(file.id());
            if (stored == null && removedOnline.containsKey(file.id())) {
                (file.sourceSha256().equals(removedOnline.get(file.id())) ? keptRemovals : changedRemovals)
                        .add(file.id());
                continue;
            }
            boolean fromDatabase = stored != null && (stored.editedInDatabase() || stored.sourceSha256() == null);
            if (fromDatabase) {
                note(journal, journaled, stored, ExamQuestionRevision.Origin.DATABASE, now);
            }
            if (stored != null && file.sourceSha256().equals(stored.sourceSha256())) {
                if (stored.editedInDatabase()) {
                    keptEdits.add(file.id());
                }
                note(journal, journaled, file, ExamQuestionRevision.Origin.FILE, now); // base des fusions à venir
                continue;
            }
            note(journal, journaled, file, ExamQuestionRevision.Origin.FILE, now);
            if (stored == null || !stored.editedInDatabase()) {
                write.add(file); // nouvelle, inchangée en base, ou importée avant la story #99 (sans empreinte)
                continue;
            }
            if (stored.fingerprint().equals(file.fingerprint())) {
                adopted.add(file.id());
                write.add(file);
                continue;
            }
            ExamQuestionRevision base = journaled.get(ExamQuestionRevision.idOf(stored.id(), stored.sourceSha256()));
            if (base == null) {
                overwritten.put(file.id(), List.of("*"));
                conflicts.add(ExamMergeConflict.of(stored, file, ExamQuestionMerge.changedFields(file, stored), now));
                write.add(file);
                continue;
            }
            ExamQuestionMerge.Result result = ExamQuestionMerge.merge(base.content(), stored, file);
            if (result.clean()) {
                merged.add(file.id());
            } else {
                overwritten.put(file.id(), result.conflicts());
                conflicts.add(ExamMergeConflict.of(stored, result.merged(), result.conflicts(), now));
            }
            write.add(result.merged());
        }
        Set<String> wantedIds = wanted.stream().map(ExamQuestion::id).collect(Collectors.toSet());
        List<ExamQuestion> removed = existing.values().stream()
                .filter(q -> q.sourceSha256() != null && !wantedIds.contains(q.id()))
                .sorted(Comparator.comparing(ExamQuestion::id)).toList();
        for (ExamQuestion q : removed) {
            if (q.editedInDatabase()) {
                note(journal, journaled, q, ExamQuestionRevision.Origin.DATABASE, now);
            }
        }
        existing.values().stream().filter(q -> q.sourceSha256() == null && !wantedIds.contains(q.id()))
                .sorted(Comparator.comparing(ExamQuestion::id))
                .forEach(q -> note(journal, journaled, q, ExamQuestionRevision.Origin.DATABASE, now));
        return new Plan(write, removed.stream().map(ExamQuestion::id).toList(), keptEdits, merged, adopted,
                overwritten, List.copyOf(journal.values()), List.copyOf(conflicts), List.copyOf(keptRemovals),
                List.copyOf(changedRemovals));
    }

    private static void note(Map<String, ExamQuestionRevision> journal, Map<String, ExamQuestionRevision> journaled,
                             ExamQuestion q, ExamQuestionRevision.Origin origin, Instant now) {
        String id = ExamQuestionRevision.idOf(q.id(), q.fingerprint());
        if (!journaled.containsKey(id) && !journal.containsKey(id)) {
            journal.put(id, ExamQuestionRevision.of(q, origin, now));
        }
    }

    /**
     * Story #114 : rend aux fichiers les questions du cours retirées en ligne (traces supprimées) puis relance
     * l'import : elles reviennent dans leur version livrée (les modifications faites en base suivent les règles de
     * l'import). Voir {@link #revertCourseToFile} pour la reprise COMPLÈTE.
     */
    public int restoreRemovedQuestions(String courseId) {
        if (removals != null) {
            removals.deleteByCourseId(courseId);
        }
        return load();
    }

    /** Écritures d'une reprise complète (pur) : à écrire, à supprimer, versions remplacées à journaliser. */
    public record Revert(List<ExamQuestion> write, List<String> delete, List<ExamQuestionRevision> journal) {
        public boolean changed() {
            return !write.isEmpty() || !delete.isEmpty();
        }
    }

    /**
     * Story #115 : reprise COMPLÈTE de l'examen d'un cours (pur) : la banque devient EXACTEMENT le fichier livré
     * ({@code file}, avec ses empreintes) : questions retirées en ligne remises, questions modifiées en base remises
     * dans leur version livrée (y compris rang), questions saisies en ligne supprimées. Toute version remplacée ou
     * supprimée qui n'est pas au journal ({@code journaled}) y est inscrite : rien n'est perdu.
     */
    public static Revert revertPlan(List<ExamQuestion> file, List<ExamQuestion> database,
                                    Map<String, ExamQuestionRevision> journaled, Instant now) {
        Map<String, ExamQuestion> stored = new HashMap<>();
        database.forEach(q -> stored.put(q.id(), q));
        Map<String, ExamQuestionRevision> journal = new LinkedHashMap<>();
        List<ExamQuestion> write = new ArrayList<>();
        for (ExamQuestion q : file) {
            ExamQuestion before = stored.get(q.id());
            if (q.equals(before)) {
                continue;
            }
            if (before != null) {
                note(journal, journaled, before, ExamQuestionJournal.originOf(before), now);
            }
            note(journal, journaled, q, ExamQuestionRevision.Origin.FILE, now);
            write.add(q);
        }
        Set<String> fileIds = file.stream().map(ExamQuestion::id).collect(Collectors.toSet());
        List<String> delete = new ArrayList<>();
        database.stream().filter(q -> !fileIds.contains(q.id())).sorted(Comparator.comparing(ExamQuestion::id))
                .forEach(q -> {
                    note(journal, journaled, q, ExamQuestionJournal.originOf(q), now);
                    delete.add(q.id());
                });
        return new Revert(List.copyOf(write), List.copyOf(delete), List.copyOf(journal.values()));
    }

    /**
     * Story #115 : rend l'examen du cours à son fichier livré ({@link #revertPlan}) : journal d'abord, puis
     * écritures ; traces de retrait et conflits à arbitrer du cours oubliés (ils portaient sur des versions écartées).
     *
     * @return reprise effectuée ; {@code null} si aucun fichier d'examen ne décrit ce cours (rien n'est écrit)
     */
    public Revert revertCourseToFile(String courseId) {
        ExamDefinition exam = catalog.find(courseId).orElse(null);
        if (exam == null) {
            return null;
        }
        List<ExamQuestion> database = repository.findByCourseIdOrderByPositionAsc(courseId);
        Map<String, ExamQuestionRevision> journaled = new HashMap<>();
        revisions.findAll().forEach(r -> journaled.put(r.id(), r));
        Revert revert = revertPlan(ExamQuestion.bankOf(exam), database, journaled, clock.instant());
        if (!revert.journal().isEmpty()) {
            revisions.saveAll(revert.journal());
        }
        if (removals != null) {
            removals.deleteByCourseId(courseId);
        }
        conflicts.deleteAllById(database.stream().map(ExamQuestion::id).toList());
        if (!revert.write().isEmpty()) {
            repository.saveAll(revert.write());
        }
        if (!revert.delete().isEmpty()) {
            repository.deleteAllById(revert.delete());
        }
        if (revert.changed()) {
            structure.evict();
            events.publishEvent(new ExamBankChanged(Set.of(courseId)));
            log.info("Exam of course '{}' reverted to its delivered file: {} question(s) written, {} removed",
                    courseId, revert.write().size(), revert.delete().size());
        }
        return revert;
    }

    /** Importe les fichiers d'examen ; renvoie le nombre de questions écrites ou supprimées. */
    public int load() {
        List<ExamQuestion> wanted = catalog.all().values().stream()
                .sorted(Comparator.comparing(ExamDefinition::courseId))
                .flatMap(exam -> ExamQuestion.bankOf(exam).stream()).toList();
        Map<String, ExamQuestion> existing = new HashMap<>();
        repository.findAll().forEach(q -> existing.put(q.id(), q));
        Map<String, ExamQuestionRevision> journaled = new HashMap<>();
        revisions.findAll().forEach(r -> journaled.put(r.id(), r));
        Map<String, String> removedOnline = new HashMap<>();
        if (removals != null) {
            Set<String> wantedIds = wanted.stream().map(ExamQuestion::id).collect(Collectors.toSet());
            List<String> obsolete = new ArrayList<>();
            removals.findAll().forEach(r -> {
                if (wantedIds.contains(r.id())) {
                    removedOnline.put(r.id(), r.sourceSha256());
                } else {
                    obsolete.add(r.id()); // la question a disparu du fichier : la trace ne sert plus
                }
            });
            if (!obsolete.isEmpty()) {
                removals.deleteAllById(obsolete);
            }
        }
        Plan plan = plan(wanted, existing, journaled, removedOnline, clock.instant());
        this.lastPlan = plan;
        if (!plan.changedRemovals().isEmpty()) {
            log.warn("Exam question bank: {} question(s) removed online have a NEW version in their exam file, which is "
                    + "not re-inserted: {}. Re-add them in the content administration (exam editor) if wanted.",
                    plan.changedRemovals().size(), plan.changedRemovals());
        }
        // Journal d'abord : une version en base n'est jamais remplacée ou supprimée avant d'être tracée.
        if (!plan.journal().isEmpty()) {
            revisions.saveAll(plan.journal());
        }
        if (!plan.write().isEmpty()) {
            repository.saveAll(plan.write());
        }
        if (!plan.delete().isEmpty()) {
            repository.deleteAllById(plan.delete());
        }
        if (!plan.conflicts().isEmpty()) {
            conflicts.saveAll(plan.conflicts()); // arbitrage par un administrateur (écran Admin)
        }
        if (!plan.write().isEmpty() || !plan.delete().isEmpty()) {
            structure.evict(); // durée des examens (lue en base) dans le cache de structure
            java.util.Set<String> courses = new java.util.TreeSet<>();
            plan.write().forEach(q -> courses.add(q.courseId()));
            plan.delete().forEach(id -> courses.add(id.substring(0, Math.max(0, id.indexOf(':')))));
            events.publishEvent(new ExamBankChanged(java.util.Set.copyOf(courses)));
        }
        if (!plan.overwrittenEdits().isEmpty()) {
            log.warn("Exam question bank: {} question(s) edited in the database conflict with a new version of their "
                    + "exam file, which wins (the database version is kept in exam_question_revisions; an administrator "
                    + "can restore it field by field in the Admin screen, then report it in the file with "
                    + "scripts/course-review.py adopt): {}", plan.overwrittenEdits().size(),
                    plan.overwrittenEdits());
        }
        if (!plan.mergedEdits().isEmpty() || !plan.adoptedEdits().isEmpty()) {
            log.info("Exam question bank: database edits merged with a new file version: {}; adopted by the file: {}",
                    plan.mergedEdits(), plan.adoptedEdits());
        }
        Map<String, ExamQuestion> after = new HashMap<>(existing);
        plan.write().forEach(q -> after.put(q.id(), q));
        plan.delete().forEach(after::remove);
        long pending = after.values().stream().filter(ExamQuestion::editedInDatabase).count();
        if (pending > 0) {
            log.warn("Exam question bank: {} question(s) edited in the database are not in the reviewed exam files "
                    + "(list: /actuator/examedits ; report them with scripts/course-review.py adopt)", pending);
        }
        log.info("Exam question bank: {} questions in the files, {} written, {} removed, {} database edit(s) kept, "
                + "{} version(s) journaled", wanted.size(), plan.write().size(), plan.delete().size(),
                plan.keptEdits().size(), plan.journal().size());
        return plan.write().size() + plan.delete().size();
    }
}
