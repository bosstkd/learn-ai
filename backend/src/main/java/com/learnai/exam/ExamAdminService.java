package com.learnai.exam;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Administration de la banque d'examen EN BASE (story #102), réservée aux administrateurs ({@code /api/admin/**}) :
 * <ul>
 *   <li>{@link #edits} : modifications faites en base à reporter dans les fichiers relus (même document que
 *   {@code /actuator/examedits}, téléchargeable depuis l'écran « Admin » pour {@code course-review.py adopt}) ;</li>
 *   <li>{@link #question}/{@link #update} : édition d'une question, avec son historique ; chaque version enregistrée
 *   est inscrite au journal AVANT d'être écrite ({@link ExamQuestionJournal}) => aucune version intermédiaire
 *   perdue ;</li>
 *   <li>{@link #conflicts}/{@link #resolve}/{@link #dismiss} : ARBITRAGE des conflits de fusion
 *   ({@link ExamMergeConflict}) champ par champ : garder le fichier relu ou rétablir la version faite en base.</li>
 * </ul>
 * Toute question écrite est validée avec les règles des fichiers ({@link ExamDefinition#validate}) : la banque
 * reste servable. Une question rétablie ou modifiée diffère du fichier relu : elle figure ensuite dans {@link #edits}.
 * Story #103 : chaque écriture publie {@link ExamBankChanged} : les flashcards suivent AUSSITÔT
 * ({@code FlashcardSeeder}), sans attendre le redémarrage.
 */
@Service
public class ExamAdminService {

    private final ExamQuestionRepository questions;
    private final ExamQuestionRevisionRepository revisions;
    private final ExamMergeConflictRepository conflicts;
    private final ExamQuestionJournal journal;
    private final ExamEditsEndpoint editsEndpoint;
    private final org.springframework.context.ApplicationEventPublisher events;

    public ExamAdminService(ExamQuestionRepository questions, ExamQuestionRevisionRepository revisions,
                            ExamMergeConflictRepository conflicts, ExamQuestionJournal journal,
                            ExamEditsEndpoint editsEndpoint,
                            org.springframework.context.ApplicationEventPublisher events) {
        this.events = events;
        this.questions = questions;
        this.revisions = revisions;
        this.conflicts = conflicts;
        this.journal = journal;
        this.editsEndpoint = editsEndpoint;
    }

    /** Version journalisée d'une question (format fichier). */
    public record RevisionView(String fingerprint, ExamQuestionRevision.Origin origin, Instant recordedAt,
                               Map<String, Object> question) {
    }

    /** Question en base (format fichier), son empreinte, et ses versions journalisées (la plus récente d'abord). */
    public record QuestionDetail(String courseId, String questionId, Map<String, Object> question, String fingerprint,
                                 String sourceSha256, boolean editedInDatabase, List<RevisionView> revisions) {
    }

    /** Valeur d'un champ en conflit : version du fichier relu (en base aujourd'hui) / version faite en base (perdue). */
    public record FieldChoice(String name, Object file, Object database) {
    }

    /** Conflit à arbitrer ; {@code current} = faux si la question a changé depuis (seul l'écarter est possible). */
    public record ConflictView(String courseId, String questionId, Instant detectedAt, boolean current,
                               List<FieldChoice> fields) {
    }

    public ExamEditsEndpoint.Report edits() {
        return editsEndpoint.edits();
    }

    public List<ConflictView> conflicts() {
        return conflicts.findAll().stream()
                .sorted(Comparator.comparing(ExamMergeConflict::courseId).thenComparing(ExamMergeConflict::questionId))
                .map(this::view).toList();
    }

    private ConflictView view(ExamMergeConflict conflict) {
        Optional<ExamQuestion> current = questions.findById(conflict.id());
        Optional<ExamQuestion> database = revisions.findById(conflict.databaseRevisionId())
                .map(ExamQuestionRevision::content);
        boolean upToDate = current.isPresent() && database.isPresent()
                && current.get().fingerprint().equals(conflict.mergedFingerprint());
        List<FieldChoice> fields = conflict.fields().stream()
                .filter(ExamQuestionMerge.FIELDS::containsKey)
                .map(name -> new FieldChoice(name,
                        current.map(q -> ExamQuestionMerge.FIELDS.get(name).apply(q)).orElse(null),
                        database.map(q -> ExamQuestionMerge.FIELDS.get(name).apply(q)).orElse(null)))
                .toList();
        return new ConflictView(conflict.courseId(), conflict.questionId(), conflict.detectedAt(), upToDate, fields);
    }

    /**
     * Arbitre le conflit : les champs {@code keepDatabase} reprennent la version faite en base, les autres gardent le
     * fichier relu ; la version obtenue est journalisée puis écrite, le conflit est clos.
     *
     * @throws ExamMergeConflictNotFoundException aucun conflit pour cette question (404)
     * @throws StaleExamEditException question modifiée depuis le conflit (409)
     * @throws InvalidExamQuestionException champ hors conflit, ou version obtenue incohérente (400)
     */
    public QuestionDetail resolve(String courseId, String questionId, List<String> keepDatabase) {
        String key = ExamQuestion.idOf(courseId, questionId);
        ExamMergeConflict conflict = conflicts.findById(key).orElseThrow(ExamMergeConflictNotFoundException::new);
        ExamQuestion current = questions.findById(key)
                .filter(q -> q.fingerprint().equals(conflict.mergedFingerprint()))
                .orElseThrow(() -> new StaleExamEditException(StaleExamEditException.CONFLICT));
        ExamQuestion database = revisions.findById(conflict.databaseRevisionId()).map(ExamQuestionRevision::content)
                .orElseThrow(() -> new StaleExamEditException(StaleExamEditException.CONFLICT));
        Set<String> keep = new HashSet<>(keepDatabase == null ? List.of() : keepDatabase);
        if (!conflict.fields().containsAll(keep)) {
            throw new InvalidExamQuestionException("keepDatabase", "Only fields in conflict can be restored.");
        }
        if (!keep.isEmpty()) {
            write(current, ExamQuestionMerge.withFields(current, database, keep));
        }
        conflicts.deleteById(key);
        return question(courseId, questionId);
    }

    /** Écarte un conflit (la version du fichier relu reste ; la version faite en base reste au journal). */
    public void dismiss(String courseId, String questionId) {
        String key = ExamQuestion.idOf(courseId, questionId);
        if (!conflicts.existsById(key)) {
            throw new ExamMergeConflictNotFoundException();
        }
        conflicts.deleteById(key);
    }

    public QuestionDetail question(String courseId, String questionId) {
        ExamQuestion q = questions.findById(ExamQuestion.idOf(courseId, questionId))
                .orElseThrow(ExamQuestionNotFoundException::new);
        List<RevisionView> history = new ArrayList<>(revisions.findByQuestionKeyOrderByRecordedAtAsc(q.id()).stream()
                .map(r -> new RevisionView(r.fingerprint(), r.origin(), r.recordedAt(),
                        ExamEditsEndpoint.fileFormat(r.content())))
                .toList());
        java.util.Collections.reverse(history);
        return new QuestionDetail(q.courseId(), q.questionId(), ExamEditsEndpoint.fileFormat(q), q.fingerprint(),
                q.sourceSha256(), q.editedInDatabase(), history);
    }

    /**
     * Remplace la question par la version proposée (format fichier) si la version affichée ({@code fingerprint}) est
     * toujours celle en base ; identifiant, position et empreinte de fichier inchangés.
     *
     * @throws ExamQuestionNotFoundException question inconnue (404)
     * @throws StaleExamEditException question modifiée depuis son affichage (409)
     * @throws InvalidExamQuestionException version incohérente (400)
     */
    public QuestionDetail update(String courseId, String questionId, ExamAdminRequests.QuestionUpdate update) {
        ExamQuestion current = questions.findById(ExamQuestion.idOf(courseId, questionId))
                .orElseThrow(ExamQuestionNotFoundException::new);
        if (update == null || update.question() == null) {
            throw new InvalidExamQuestionException("question", "The question is required.");
        }
        if (!current.fingerprint().equals(update.fingerprint())) {
            throw new StaleExamEditException(StaleExamEditException.QUESTION);
        }
        ExamAdminRequests.AdminQuestion body = update.question();
        if (body.id() != null && !body.id().equals(questionId)) {
            throw new InvalidExamQuestionException("id", "The question id cannot be changed here.");
        }
        ExamDefinition.QuestionType type;
        try {
            type = body.type() == null || body.type().isBlank() ? ExamDefinition.QuestionType.CHOICE
                    : ExamDefinition.QuestionType.valueOf(body.type().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new InvalidExamQuestionException("type", "Unknown question type.");
        }
        ExamDefinition.Question proposed = new ExamDefinition.Question(questionId, body.prompt(), body.options(),
                body.correctOptionId(), body.explanation(), type, body.acceptedAnswers(), body.section(),
                body.formerIds());
        ExamQuestion edited = new ExamQuestion(current.id(), courseId, questionId, current.position(),
                proposed.type(), proposed.prompt(), proposed.options(), proposed.correctOptionId(),
                proposed.acceptedAnswers(), proposed.explanation(), proposed.section(), proposed.formerIds(),
                current.sourceSha256());
        write(current, edited);
        return question(courseId, questionId);
    }

    /** Valide la banque avec {@code edited}, journalise l'ancienne puis la nouvelle version, puis écrit. */
    private void write(ExamQuestion current, ExamQuestion edited) {
        List<ExamDefinition.Question> bank = questions.findByCourseIdOrderByPositionAsc(current.courseId()).stream()
                .map(q -> q.id().equals(edited.id()) ? edited.toQuestion() : q.toQuestion()).toList();
        try {
            new ExamDefinition(current.courseId(), bank).validate(current.courseId());
        } catch (IllegalArgumentException e) {
            throw new InvalidExamQuestionException("question", e.getMessage());
        }
        // Journal d'abord : ni la version remplacée ni la nouvelle ne peuvent se perdre.
        journal.record(current, ExamQuestionJournal.originOf(current));
        journal.record(edited, ExamQuestionJournal.originOf(edited));
        questions.save(edited);
        events.publishEvent(new ExamBankChanged(Set.of(edited.courseId())));
    }
}
