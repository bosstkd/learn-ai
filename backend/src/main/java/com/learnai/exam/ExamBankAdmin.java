package com.learnai.exam;

import com.learnai.error.ErrorCode;
import com.learnai.course.CourseNotFoundException;
import com.learnai.roadmap.ContentAdminException;
import com.learnai.roadmap.Course;
import com.learnai.roadmap.CourseRepository;
import com.learnai.roadmap.RoadmapCatalog;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/**
 * Story #30 : administration de l'examen ENTIER d'un cours ({@code /api/admin/exams/courses/{courseId}}) : création
 * de l'examen d'un cours créé en ligne, ajout, modification, réordonnancement et retrait de questions. La banque est
 * validée avec les règles des fichiers ({@link ExamDefinition#validate} : 3 à 30 questions...) ; chaque version
 * remplacée ou retirée et chaque nouvelle version est inscrite au journal AVANT l'écriture
 * ({@link ExamQuestionJournal}). Une question conservée garde son empreinte de fichier ({@code sourceSha256}) : les
 * règles d'import ({@link ExamBankSeeder}) s'appliquent ; une question nouvelle est « saisie en base » (jamais
 * supprimée par l'import). Après écriture : durée des cours recalculée ({@link RoadmapCatalog#evict}) et
 * {@link ExamBankChanged} (flashcards).
 */
@Service
public class ExamBankAdmin {

    private final ExamQuestionRepository questions;
    private final ExamQuestionJournal journal;
    private final CourseRepository courses;
    private final RoadmapCatalog catalog;
    private final ApplicationEventPublisher events;
    private final ExamQuestionRemovalRepository removals;
    private final java.time.Clock clock;
    private final com.learnai.course.CourseContentRepository contents;
    private final com.learnai.course.OnlineCourseReviews onlineReviews;

    public ExamBankAdmin(ExamQuestionRepository questions, ExamQuestionJournal journal, CourseRepository courses,
                         RoadmapCatalog catalog, ApplicationEventPublisher events,
                         ExamQuestionRemovalRepository removals, java.time.Clock clock,
                         com.learnai.course.CourseContentRepository contents,
                         com.learnai.course.OnlineCourseReviews onlineReviews) {
        this.contents = contents;
        this.onlineReviews = onlineReviews;
        this.removals = removals;
        this.clock = clock;
        this.questions = questions;
        this.journal = journal;
        this.courses = courses;
        this.catalog = catalog;
        this.events = events;
    }

    /**
     * Banque d'un cours au format des fichiers ; {@code valid} = servie aux apprenants (condition de publication).
     * Story #127 : {@code minBankSize} = {@link ExamDefinition#MIN_BANK_SIZE} (seule source : le modèle d'examen du
     * front en dépend).
     */
    public record BankView(String courseId, String fingerprint, boolean valid, boolean published,
                           int questionsPerAttempt, List<Map<String, Object>> questions, int minBankSize) {
    }

    /** @throws CourseNotFoundException cours inconnu (publié ou non) */
    public BankView view(String courseId) {
        Course course = courses.findById(courseId).orElseThrow(CourseNotFoundException::new);
        List<ExamQuestion> bank = questions.findByCourseIdOrderByPositionAsc(courseId);
        return new BankView(courseId, fingerprintOf(bank), isValid(courseId, bank), course.isPublished(),
                Math.min(ExamDefinition.QUESTIONS_PER_ATTEMPT, bank.size()),
                bank.stream().map(ExamEditsEndpoint::fileFormat).toList(), ExamDefinition.MIN_BANK_SIZE);
    }

    /**
     * Remplace la banque du cours par {@code update.questions()} (dans cet ordre).
     *
     * @throws CourseNotFoundException       cours inconnu (404)
     * @throws StaleExamEditException        banque modifiée depuis son affichage (409)
     * @throws InvalidExamQuestionException  banque incohérente (400, {@code errors.questions})
     */
    public BankView replace(String courseId, ExamAdminRequests.BankUpdate update) {
        Course course = courses.findById(courseId).orElseThrow(CourseNotFoundException::new);
        requireEditableWithoutReview(course);
        if (update == null || update.questions() == null) {
            throw new InvalidExamQuestionException("questions", ErrorCode.EXAM_QUESTIONS_REQUIRED);
        }
        List<ExamQuestion> current = questions.findByCourseIdOrderByPositionAsc(courseId);
        if (!fingerprintOf(current).equals(update.fingerprint())) {
            throw new StaleExamEditException(ErrorCode.EXAM_STALE_BANK);
        }
        List<ExamDefinition.Question> proposed = new ArrayList<>();
        for (ExamAdminRequests.AdminQuestion body : update.questions()) {
            if (body == null) {
                throw new InvalidExamQuestionException("questions", ErrorCode.EXAM_EMPTY_QUESTION);
            }
            proposed.add(body.toQuestion(body.id() == null ? null : body.id().trim()));
        }
        try {
            new ExamDefinition(courseId, proposed).validate(courseId);
        } catch (IllegalArgumentException e) {
            throw new InvalidExamQuestionException("questions", ErrorCode.EXAM_QUESTION_REJECTED,
                    Map.of("detail", String.valueOf(e.getMessage())));
        }
        requireEnglishIfPublished(courseId, proposed, "questions");
        Map<String, ExamQuestion> existing = current.stream()
                .collect(Collectors.toMap(ExamQuestion::questionId, Function.identity()));
        List<ExamQuestion> wanted = plan(courseId, proposed, existing);
        Set<String> wantedIds = wanted.stream().map(ExamQuestion::id).collect(Collectors.toSet());
        List<ExamQuestion> removed = current.stream().filter(q -> !wantedIds.contains(q.id())).toList();
        List<ExamQuestion> changed = wanted.stream()
                .filter(q -> existing.get(q.questionId()) == null
                        || !existing.get(q.questionId()).fingerprint().equals(q.fingerprint()))
                .toList();
        // Journal d'abord : aucune version (remplacée, retirée, nouvelle) ne peut se perdre.
        for (ExamQuestion q : changed) {
            ExamQuestion before = existing.get(q.questionId());
            if (before != null) {
                journal.record(before, ExamQuestionJournal.originOf(before));
            }
            journal.record(q, ExamQuestionJournal.originOf(q));
        }
        removed.forEach(q -> journal.record(q, ExamQuestionJournal.originOf(q)));
        // Story #114 : une question des fichiers retirée ici ne revient pas au redémarrage ; remise, elle est rendue.
        rememberRemovals(removed);
        removals.deleteAllById(wantedIds);
        if (!changed.isEmpty()) {
            questions.saveAll(changed);
        }
        if (!removed.isEmpty()) {
            questions.deleteAllById(removed.stream().map(ExamQuestion::id).toList());
        }
        if (!changed.isEmpty() || !removed.isEmpty()) {
            written(courseId);
        }
        return view(courseId);
    }

    /**
     * Story #114/#115 : avec {@code CONTENT_REQUIRE_HUMAN_REVIEW=true}, l'examen d'un cours PUBLIÉ dont le contenu est
     * géré en ligne ne change pas sans nouvelle relecture (dépublier, modifier, relire, republier) : même règle pour
     * l'examen entier ({@link #replace}) et pour l'éditeur question par question / l'arbitrage des conflits
     * ({@link ExamAdminService}), qui DÉPUBLIAIT le cours en silence au lieu de refuser.
     *
     * @throws ContentAdminException 409 {@link ContentAdminException#PUBLISHED_NEEDS_REVIEW}
     */
    public void requireEditableWithoutReview(String courseId) {
        courses.findById(courseId).ifPresent(this::requireEditableWithoutReview);
    }

    private void requireEditableWithoutReview(Course course) {
        if (onlineReviews.required() && course.isPublished() && contents.findById(course.getId())
                .map(com.learnai.course.CourseContent::isEditedOnline).orElse(false)) {
            throw new ContentAdminException(409, ErrorCode.CONTENT_PUBLISHED_NEEDS_REVIEW);
        }
    }

    /**
     * Story #115 : texte rédigé d'un examen (énoncés, options, réponses acceptées, explications), tel que contrôlé
     * par {@link com.learnai.course.EnglishText} (pur).
     */
    public static String englishTextOf(List<ExamDefinition.Question> questions) {
        StringBuilder text = new StringBuilder();
        for (ExamDefinition.Question q : questions) {
            text.append(q.prompt()).append('\n');
            if (q.options() != null) {
                q.options().forEach(o -> text.append(o.label()).append('\n'));
            }
            if (q.acceptedAnswers() != null) {
                q.acceptedAnswers().forEach(a -> text.append(a).append('\n'));
            }
            text.append(q.explanation() == null ? "" : q.explanation()).append('\n');
        }
        return text.toString();
    }

    /** Story #128 : cohérence des variantes françaises de l'examen EN BASE (publication). */
    public com.learnai.i18n.TranslationConsistency.Report translationReport(String courseId) {
        return ExamTranslations.check("exam:" + courseId, questions.findByCourseIdOrderByPositionAsc(courseId).stream()
                .map(ExamQuestion::toQuestion).toList());
    }

    /** Story #115 : problèmes de langue de l'examen EN BASE du cours (vide = anglais correct ou pas d'examen). */
    public List<String> englishIssues(String courseId) {
        List<ExamDefinition.Question> bank = questions.findByCourseIdOrderByPositionAsc(courseId).stream()
                .map(ExamQuestion::toQuestion).toList();
        return bank.isEmpty() ? List.of()
                : com.learnai.course.EnglishText.issues(courseId, "exam", englishTextOf(bank), false);
    }

    /**
     * Story #115 : l'examen d'un cours PUBLIÉ ne s'enregistre qu'en anglais correct ({@link com.learnai.course.EnglishText},
     * contrôles des fichiers livrés) ; un cours non publié peut l'être (problèmes listés, publication bloquée).
     *
     * @throws InvalidExamQuestionException 400 {@code errors.<field>}
     */
    void requireEnglishIfPublished(String courseId, List<ExamDefinition.Question> bank, String field) {
        boolean published = courses.findById(courseId).map(Course::isPublished).orElse(false);
        if (!published) {
            return;
        }
        List<String> issues = com.learnai.course.EnglishText.issues(courseId, "exam", englishTextOf(bank), false);
        if (!issues.isEmpty()) {
            throw new InvalidExamQuestionException(field, ErrorCode.CONTENT_ENGLISH_REQUIRED,
                    Map.of("detail", String.join("; ", issues)));
        }
    }


    /** Documents voulus (pur) : position = rang ; une question conservée garde son empreinte de fichier. */
    static List<ExamQuestion> plan(String courseId, List<ExamDefinition.Question> proposed,
                                   Map<String, ExamQuestion> existing) {
        List<ExamQuestion> wanted = new ArrayList<>();
        for (int i = 0; i < proposed.size(); i++) {
            ExamDefinition.Question q = proposed.get(i);
            ExamQuestion before = existing.get(q.id());
            wanted.add(ExamQuestion.from(courseId, q.id(), i, q, before == null ? null : before.sourceSha256()));
        }
        return wanted;
    }

    /**
     * Supprime tout l'examen d'un cours NON publié (règle de publication : un cours publié garde son examen).
     *
     * @throws CourseNotFoundException cours inconnu (404)
     * @throws ContentAdminException   cours publié (409)
     */
    public void delete(String courseId) {
        Course course = courses.findById(courseId).orElseThrow(CourseNotFoundException::new);
        if (course.isPublished()) {
            throw new ContentAdminException(409, ErrorCode.CONTENT_PUBLISHED_KEEPS_EXAM);
        }
        deleteBank(courseId);
    }

    /** Supprime la banque (journalisée), sans contrôle : suppression d'un cours créé en ligne. */
    public void deleteBank(String courseId) {
        List<ExamQuestion> bank = questions.findByCourseIdOrderByPositionAsc(courseId);
        if (bank.isEmpty()) {
            return;
        }
        bank.forEach(q -> journal.record(q, ExamQuestionJournal.originOf(q)));
        rememberRemovals(bank);
        questions.deleteAllById(bank.stream().map(ExamQuestion::id).toList());
        written(courseId);
    }

    /** Trace des questions LIVRÉES retirées en ligne (story #114) : l'import ne les réinsère plus. */
    private void rememberRemovals(List<ExamQuestion> removed) {
        List<ExamQuestionRemoval> fromFiles = removed.stream().filter(q -> q.sourceSha256() != null)
                .map(q -> ExamQuestionRemoval.of(q, clock.instant())).toList();
        if (!fromFiles.isEmpty()) {
            removals.saveAll(fromFiles);
        }
    }

    /** L'examen du cours est-il servi aux apprenants (banque en base valide) ? */
    public boolean hasExam(String courseId) {
        return servedBankSize(courseId) > 0;
    }

    /**
     * Nombre de questions de la banque SERVIE (0 si aucune ou invalide), 1 lecture. Story #57 : un cours ne se publie
     * qu'avec une banque d'au moins {@link ExamDefinition#MIN_BANK_SIZE} questions.
     */
    public int servedBankSize(String courseId) {
        List<ExamQuestion> bank = questions.findByCourseIdOrderByPositionAsc(courseId);
        return isValid(courseId, bank) ? bank.size() : 0;
    }

    private void written(String courseId) {
        catalog.evict(); // durée d'examen = taille de la banque
        events.publishEvent(new ExamBankChanged(Set.of(courseId)));
    }

    private static boolean isValid(String courseId, List<ExamQuestion> bank) {
        if (bank.isEmpty()) {
            return false;
        }
        try {
            new ExamDefinition(courseId, bank.stream().map(ExamQuestion::toQuestion).toList()).validate(courseId);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** Empreinte de la banque (pur) : SHA-256 des empreintes des questions, dans l'ordre. */
    static String fingerprintOf(List<ExamQuestion> bank) {
        StringBuilder all = new StringBuilder();
        bank.forEach(q -> all.append(q.fingerprint()).append('\n'));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(all.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
