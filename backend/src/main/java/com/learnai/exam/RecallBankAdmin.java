package com.learnai.exam;

import com.learnai.error.ErrorCode;
import com.learnai.course.CourseNotFoundException;
import com.learnai.course.CourseReadingService;
import com.learnai.course.EnglishText;
import com.learnai.exam.ExamAdminRequests.AdminQuestion;
import com.learnai.roadmap.ContentAdminException;
import com.learnai.roadmap.Course;
import com.learnai.roadmap.CourseRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndReplaceOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

/**
 * Story #111 : administration de la banque de RAPPEL d'un cours ({@code /api/admin/recall/courses/{courseId}}),
 * comme l'examen entier ({@link ExamBankAdmin}) : affichage au format des fichiers, remplacement de la banque
 * (validée avec les règles des fichiers {@link RecallBank#validate} : identifiants, section existante du cours,
 * énoncé jamais repris de l'examen EN BASE ; anglais exigé pour un cours publié), JOURNAL de toutes les versions
 * ({@link RecallBankRevision}, inscrit avant l'écriture), reprise du fichier livré ({@link #revert}). Écriture
 * conditionnée par l'empreinte affichée (409 sinon) ; publie {@link ExamBankChanged} (flashcards de rappel).
 */
@Service
public class RecallBankAdmin {

    /** Message d'erreur 400. */
    public static final String INVALID = ErrorCode.RECALL_INVALID_QUESTIONS.message();
    /** 409 : aucun fichier livré pour ce cours. */
    public static final String NO_FILE = ErrorCode.RECALL_NO_FILE.message();

    private final RecallBankRepository banks;
    private final RecallBankRevisionRepository revisions;
    private final RecallBankSeeder seeder;
    private final RecallFiles files;
    private final CourseRepository courses;
    private final CourseReadingService reading;
    private final ExamBank exams;
    private final ExamBankAdmin examAdmin;
    private final MongoTemplate mongo;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public RecallBankAdmin(RecallBankRepository banks, RecallBankRevisionRepository revisions, RecallBankSeeder seeder,
                           RecallFiles files, CourseRepository courses, CourseReadingService reading, ExamBank exams,
                           ExamBankAdmin examAdmin, MongoTemplate mongo, ApplicationEventPublisher events,
                           Clock clock) {
        this.banks = banks;
        this.revisions = revisions;
        this.seeder = seeder;
        this.files = files;
        this.courses = courses;
        this.reading = reading;
        this.exams = exams;
        this.examAdmin = examAdmin;
        this.mongo = mongo;
        this.events = events;
        this.clock = clock;
    }

    /** Section du cours (choix de {@code section}). */
    public record SectionRef(int order, String title) {
    }

    /**
     * Banque d'un cours : {@code editedOnline} = la base fait foi ; {@code fromFiles} = un fichier livré existe
     * (reprise possible) ; {@code fileUpdatePending} = fichier plus récent non appliqué.
     */
    public record RecallBankView(String courseId, String fingerprint, boolean editedOnline, boolean fromFiles,
                                 boolean fileUpdatePending, boolean published, List<SectionRef> sections,
                                 List<AdminQuestion> questions, List<String> languageIssues) {
    }

    /** Version inscrite au journal. */
    public record RevisionView(String fingerprint, RecallBankRevision.Origin origin, Instant recordedAt,
                               String recordedBy, boolean current, List<AdminQuestion> questions) {
    }

    /** @throws CourseNotFoundException cours inconnu (404) */
    public RecallBankView view(String courseId) {
        Course course = courses.findById(courseId).orElseThrow(CourseNotFoundException::new);
        RecallBankEntry entry = banks.findById(courseId).orElse(null);
        List<AdminQuestion> questions = entry == null ? List.of() : entry.questions();
        List<SectionRef> sections = new ArrayList<>();
        reading.sectionTitles(courseId).forEach((order, title) -> sections.add(new SectionRef(order, title)));
        return new RecallBankView(courseId, fingerprintOf(entry), entry != null && entry.editedOnline(),
                files.has(courseId), entry != null && entry.fileUpdatePending(), course.isPublished(), sections,
                questions, englishIssues(courseId, safeQuestions(questions)));
    }

    /** Story #128 : cohérence des variantes françaises de la banque de rappel EN BASE (publication). */
    public com.learnai.i18n.TranslationConsistency.Report translationReport(String courseId) {
        return banks.findById(courseId)
                .map(e -> ExamTranslations.check("recall:" + courseId, safeQuestions(e.questions())))
                .orElse(com.learnai.i18n.TranslationConsistency.Report.empty());
    }

    /** Problèmes de langue de la banque de rappel EN BASE du cours (vide = anglais correct ou pas de banque). */
    public List<String> englishIssues(String courseId) {
        return banks.findById(courseId).map(e -> englishIssues(courseId, safeQuestions(e.questions())))
                .orElse(List.of());
    }

    private static List<String> englishIssues(String courseId, List<ExamDefinition.Question> questions) {
        return questions.isEmpty() ? List.of()
                : EnglishText.issues(courseId, "recall", ExamBankAdmin.englishTextOf(questions), false);
    }

    private static List<ExamDefinition.Question> safeQuestions(List<AdminQuestion> stored) {
        try {
            return RecallQuestions.questions(stored);
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    private static String fingerprintOf(RecallBankEntry entry) {
        return entry == null ? RecallQuestions.fingerprint(List.of()) : entry.fingerprint();
    }

    /**
     * Remplace la banque de rappel du cours par {@code update.questions()} (dans cet ordre ; vide = aucune question
     * de rappel pour ce cours).
     *
     * @throws CourseNotFoundException cours inconnu (404)
     * @throws StaleExamEditException  banque modifiée depuis son affichage (409)
     * @throws ContentAdminException   400 {@code errors.questions} (règles des fichiers, section, anglais)
     */
    public RecallBankView replace(String courseId, ExamAdminRequests.BankUpdate update, String by) {
        Course course = courses.findById(courseId).orElseThrow(CourseNotFoundException::new);
        examAdmin.requireEditableWithoutReview(courseId);
        if (update == null || update.questions() == null) {
            throw ContentAdminException.invalid(ErrorCode.RECALL_INVALID_QUESTIONS, "questions", ErrorCode.EXAM_QUESTIONS_REQUIRED);
        }
        RecallBankEntry current = banks.findById(courseId).orElse(null);
        String shown = fingerprintOf(current);
        if (!shown.equals(update.fingerprint())) {
            throw new StaleExamEditException(ErrorCode.EXAM_STALE_RECALL);
        }
        List<ExamDefinition.Question> proposed = new ArrayList<>();
        for (AdminQuestion body : update.questions()) {
            if (body == null) {
                throw ContentAdminException.invalid(ErrorCode.RECALL_INVALID_QUESTIONS, "questions", ErrorCode.EXAM_EMPTY_QUESTION);
            }
            try {
                proposed.add(body.toQuestion(body.id() == null ? null : body.id().trim()));
            } catch (InvalidExamQuestionException e) {
                throw ContentAdminException.invalid(ErrorCode.RECALL_INVALID_QUESTIONS, "questions", ErrorCode.EXAM_UNKNOWN_QUESTION_TYPE);
            }
        }
        validate(courseId, proposed, reading.sectionTitles(courseId),
                exams.find(courseId).orElse(null));
        List<String> issues = englishIssues(courseId, proposed);
        if (course.isPublished() && !issues.isEmpty()) {
            throw ContentAdminException.invalid(ErrorCode.RECALL_INVALID_QUESTIONS, "questions",
                    ErrorCode.CONTENT_ENGLISH_REQUIRED, Map.of("detail", String.join("; ", issues)));
        }
        Instant now = clock.instant();
        RecallBankEntry base = current != null ? current
                : new RecallBankEntry(courseId, List.of(), shown, null, null, true, now, by);
        RecallBankEntry edited = base.editedOnline(proposed, now, by);
        if (current != null && current.fingerprint().equals(edited.fingerprint()) && current.editedOnline()) {
            return view(courseId);
        }
        // Journal d'abord : aucune version ne peut se perdre.
        if (current != null) {
            seeder.journal(current, now, current.updatedBy());
        }
        seeder.journal(edited, now, by);
        write(current, edited);
        events.publishEvent(new ExamBankChanged(Set.of(courseId)));
        return view(courseId);
    }

    /** Écriture conditionnée par la version lue (409 si une autre écriture est passée entre-temps). */
    private void write(RecallBankEntry current, RecallBankEntry edited) {
        if (current == null) {
            try {
                mongo.insert(edited);
            } catch (DuplicateKeyException e) {
                throw new StaleExamEditException(ErrorCode.EXAM_STALE_RECALL);
            }
            return;
        }
        Query query = Query.query(Criteria.where("_id").is(current.courseId())
                .and("fingerprint").is(current.fingerprint()).and("updatedAt").is(current.updatedAt()));
        RecallBankEntry replaced = mongo.findAndReplace(query, edited, FindAndReplaceOptions.none());
        if (replaced == null) {
            throw new StaleExamEditException(ErrorCode.EXAM_STALE_RECALL);
        }
    }

    /**
     * Règles d'une banque proposée en ligne (pure) : celles des fichiers ({@link RecallBank#validate}, contre
     * l'examen {@code exam} EN BASE) et section existante dans le cours ({@code sections} : numéro -> titre).
     *
     * @throws ContentAdminException 400 {@code errors.questions}
     */
    static void validate(String courseId, List<ExamDefinition.Question> proposed, Map<Integer, String> sections,
                         ExamDefinition exam) {
        if (proposed.isEmpty()) {
            return;
        }
        try {
            RecallBank.validate(new RecallBank.RecallFile(courseId, proposed), courseId, exam);
        } catch (IllegalArgumentException e) {
            String message = e.getMessage() == null ? "" : e.getMessage();
            String prefix = "recall/" + courseId + ".json: ";
            throw ContentAdminException.rejected(ErrorCode.RECALL_INVALID_QUESTIONS, "questions",
                    message.startsWith(prefix) ? message.substring(prefix.length()) : message);
        }
        for (ExamDefinition.Question q : proposed) {
            if (!sections.containsKey(q.section())) {
                throw ContentAdminException.invalid(ErrorCode.RECALL_INVALID_QUESTIONS, "questions",
                        ErrorCode.RECALL_SECTION_MISSING, Map.of("questionId", q.id(), "section", q.section()));
            }
        }
    }

    /**
     * Rend la banque au fichier livré (journalisé).
     *
     * @throws ContentAdminException 409 sans fichier livré
     */
    public RecallBankView revert(String courseId, String by) {
        courses.findById(courseId).orElseThrow(CourseNotFoundException::new);
        if (!files.has(courseId)) {
            throw new ContentAdminException(409, ErrorCode.RECALL_NO_FILE);
        }
        examAdmin.requireEditableWithoutReview(courseId);
        seeder.revertToFile(courseId, by);
        return view(courseId);
    }

    /** Reprise complète d'un cours ({@code ContentAdminService.revert}) : banque = fichier, ou supprimée. */
    public void revertCourseToFile(String courseId, String by) {
        seeder.revertToFile(courseId, by);
    }

    /** Suppression d'un cours créé en ligne : sa banque est journalisée puis supprimée. */
    public void deleteBank(String courseId) {
        banks.findById(courseId).ifPresent(entry -> {
            seeder.journal(entry, clock.instant(), entry.updatedBy());
            banks.deleteById(courseId);
            events.publishEvent(new ExamBankChanged(Set.of(courseId)));
        });
    }

    /**
     * Story #121 : banques modifiées en ligne absentes des fichiers livrés, au format des fichiers, pour
     * {@code course-review.py adopt-recall} ({@link RecallEdits}).
     */
    public RecallEdits.Export edits() {
        List<RecallBankEntry> entries = banks.findAll();
        List<RecallEdits.Edit> edits = RecallEdits.of(entries, files.all(), (courseId, fingerprint) ->
                revisions.findById(RecallBankRevision.idOf(courseId, fingerprint))
                        .map(RecallBankRevision::questions).orElse(null));
        return new RecallEdits.Export(RecallEdits.FILE_NAME, RecallEdits.FORMAT, edits);
    }

    /** Journal des versions du cours, plus récente d'abord. */
    public List<RevisionView> revisions(String courseId) {
        courses.findById(courseId).orElseThrow(CourseNotFoundException::new);
        String current = banks.findById(courseId).map(RecallBankEntry::fingerprint).orElse(null);
        return revisions.findByCourseIdOrderByRecordedAtDesc(courseId).stream()
                .map(r -> new RevisionView(r.fingerprint(), r.origin(), r.recordedAt(), r.recordedBy(),
                        r.fingerprint().equals(current), r.questions()))
                .toList();
    }
}
