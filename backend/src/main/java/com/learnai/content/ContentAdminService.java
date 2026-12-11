package com.learnai.content;

import com.learnai.course.CourseContent;
import com.learnai.course.CourseContentRepository;
import com.learnai.course.CourseMarkdown;
import com.learnai.course.CourseNotFoundException;
import com.learnai.course.CourseContentSeeder;
import com.learnai.course.CourseReviews;
import com.learnai.course.CourseSection;
import com.learnai.course.EnglishText;
import com.learnai.course.OnlineCourseReviews;
import com.learnai.exam.ExamBankAdmin;
import com.learnai.exam.ExamBankSeeder;
import com.learnai.exam.ExamDefinition;
import com.learnai.flashcard.FlashcardAdminService;
import com.learnai.flashcard.FlashcardSeeder;
import com.learnai.error.ErrorCode;
import com.learnai.error.FieldErrors;
import com.learnai.roadmap.ContentAdminException;
import com.learnai.roadmap.Course;
import com.learnai.roadmap.CourseRepository;
import com.learnai.roadmap.PrerequisiteGraph;
import com.learnai.roadmap.Roadmap;
import com.learnai.roadmap.RoadmapCatalog;
import com.learnai.roadmap.RoadmapDefinition;
import com.learnai.roadmap.RoadmapNotFoundException;
import com.learnai.roadmap.RoadmapRepository;
import com.learnai.roadmap.RoadmapSeeder;
import com.learnai.roadmap.RoadmapService;
import com.learnai.roadmap.Step;
import com.learnai.roadmap.StepRepository;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * Story #30 : administration des étapes et des cours, sans intervention technique. Règles :
 * <ul>
 *   <li>un cours se crée NON publié : invisible des apprenants ({@link RoadmapCatalog} ne charge que les cours
 *   publiés) jusqu'à {@link #publish} ;</li>
 *   <li>un cours ne peut être publié QUE s'il a un contenu et un examen servi ({@link ExamBankAdmin#hasExam}) d'au moins
 *       {@link ExamDefinition#MIN_BANK_SIZE} questions (story #57) ;</li>
 *   <li>le Markdown est validé comme les fichiers ({@link CourseMarkdown#split} : sections {@code ## }, points clés,
 *   800 mots au plus...) ; {@link #preview} montre le découpage sans rien écrire ;</li>
 *   <li>tout cours ou toute étape écrit ici est « géré en ligne » ({@code editedOnline}) : le chargement des
 *   fichiers au démarrage ne le remplace ni ne le supprime plus (la base fait foi) ;</li>
 *   <li>le graphe de prérequis reste valide ({@link PrerequisiteGraph}) ;</li>
 *   <li>seuls un cours créé en ligne et non publié, et une étape créée en ligne, sans cours et non requise,
 *   peuvent être supprimés (un cours des fichiers se dépublie).</li>
 * </ul>
 * Toute écriture invalide le cache de structure de toutes les instances ({@link RoadmapCatalog#evict}).
 */
@Service
public class ContentAdminService {

    /** Début du message d'une modification de cours publié refusée pour sa langue (story #115). */

    /** Identifiant de cours ou d'étape : slug. */
    static final Pattern SLUG = Pattern.compile("[a-z0-9][a-z0-9-]{1,62}");
    static final int MAX_TITLE_LENGTH = 120;
    static final int MAX_TEXT_LENGTH = 1000;

    private final RoadmapRepository roadmaps;
    private final StepRepository steps;
    private final CourseRepository courses;
    private final CourseContentRepository contents;
    private final ExamBankAdmin exams;
    private final FlashcardAdminService flashcards;
    private final FlashcardSeeder flashcardSeeder;
    private final RoadmapCatalog catalog;
    private final RoadmapSeeder roadmapSeeder;
    private final CourseContentSeeder contentSeeder;
    private final ExamBankSeeder examSeeder;
    private final OnlineCourseReviews onlineReviews;
    private final CourseReviews fileReviews;
    private final com.learnai.exam.RecallBankAdmin recall;

    public ContentAdminService(RoadmapRepository roadmaps, StepRepository steps, CourseRepository courses,
                               CourseContentRepository contents, ExamBankAdmin exams,
                               FlashcardAdminService flashcards, FlashcardSeeder flashcardSeeder,
                               RoadmapCatalog catalog, RoadmapSeeder roadmapSeeder, CourseContentSeeder contentSeeder,
                               ExamBankSeeder examSeeder, OnlineCourseReviews onlineReviews,
                               CourseReviews fileReviews, com.learnai.exam.RecallBankAdmin recall) {
        this.recall = recall;
        this.roadmapSeeder = roadmapSeeder;
        this.contentSeeder = contentSeeder;
        this.examSeeder = examSeeder;
        this.onlineReviews = onlineReviews;
        this.fileReviews = fileReviews;
        this.roadmaps = roadmaps;
        this.steps = steps;
        this.courses = courses;
        this.contents = contents;
        this.exams = exams;
        this.flashcards = flashcards;
        this.flashcardSeeder = flashcardSeeder;
        this.catalog = catalog;
    }

    // ---------------------------------------------------------------- structure

    /** Structure complète de la roadmap ({@code null} = roadmap par défaut). */
    public ContentAdmin.Structure structure(String roadmapId) {
        String id = roadmapId == null || roadmapId.isBlank() ? RoadmapService.DEFAULT_ROADMAP_ID : roadmapId;
        Roadmap roadmap = roadmaps.findById(id).orElseThrow(RoadmapNotFoundException::new);
        List<Step> stepList = steps.findByRoadmapIdOrderByOrderAsc(id);
        List<Course> courseList = courses.findByRoadmapIdOrderByOrderAsc(id);
        Set<String> visible = RoadmapCatalog.visibleSteps(stepList, courseList).stream().map(Step::getId)
                .collect(Collectors.toSet());
        Map<String, List<Course>> byStep = courseList.stream().collect(Collectors.groupingBy(Course::getStepId));
        Set<String> pendingContents = contents.findByPendingFileSha256IsNotNull().stream()
                .map(CourseContentRepository.IdOnly::getId).collect(Collectors.toSet());
        // Story #131 : indicateur de traduction par cours (nombre de textes français absents).
        Map<String, CourseContent> contentById = new java.util.HashMap<>();
        contents.findAllById(courseList.stream().map(Course::getId).toList())
                .forEach(c -> contentById.put(c.getId(), c));
        List<ContentAdmin.StepItem> items = stepList.stream().map(s -> new ContentAdmin.StepItem(s.getId(),
                s.getOrder(), s.getTitle(), s.getDescription(), s.getPrerequisites(), s.isCreatedOnline(),
                s.isEditedOnline(), !visible.contains(s.getId()),
                byStep.getOrDefault(s.getId(), List.of()).stream()
                        .sorted(Comparator.comparingInt(Course::getOrder).thenComparing(Course::getId))
                        .map(c -> new ContentAdmin.CourseItem(c.getId(), c.getOrder(), c.getTitle(), c.getSummary(),
                                c.isPublished(), c.isCreatedOnline(), c.isEditedOnline(), exams.hasExam(c.getId()),
                                c.getPendingFileSha256() != null || pendingContents.contains(c.getId()),
                                !c.isCreatedOnline() && (c.isEditedOnline() || pendingContents.contains(c.getId())),
                                translationReport(c, contentById.get(c.getId())).missing().size()))
                        .toList(), s.getPendingFileSha256() != null, !s.isCreatedOnline() && s.isEditedOnline(),
                french(s.getTitleText()), french(s.getDescriptionText()), s.isPublished(),
                RoadmapCatalog.publicationOf(s, byStep.getOrDefault(s.getId(), List.of())).name()))
                .toList();
        List<ContentAdmin.RoadmapRef> all = roadmaps.findAll().stream()
                .sorted(Comparator.comparing((Roadmap r) -> !RoadmapService.DEFAULT_ROADMAP_ID.equals(r.getId()))
                        .thenComparing(Roadmap::getId))
                .map(r -> new ContentAdmin.RoadmapRef(r.getId(), r.getTitle())).toList();
        return new ContentAdmin.Structure(id, roadmap.getTitle(), all, items);
    }

    // ---------------------------------------------------------------- cours

    public ContentAdmin.CourseDetail course(String courseId) {
        return detail(courses.findById(courseId).orElseThrow(CourseNotFoundException::new));
    }

    /**
     * Aperçu du Markdown (rien n'est écrit) avec les problèmes du contrôle d'anglais ({@code courseId} facultatif :
     * exceptions de langue du cours). @throws ContentAdminException Markdown invalide (400)
     */
    public ContentAdmin.Preview preview(String courseId, String markdown) {
        List<CourseSection> sections = split("preview", markdown);
        return new ContentAdmin.Preview(sections, CourseMarkdown.totalMinutes(sections),
                CourseMarkdown.practiceMinutes(sections),
                EnglishText.issues(courseId == null ? "" : courseId, "course", markdown, false),
                CourseMarkdown.lessonSummary("preview", markdown));
    }

    /** Aperçu sans cours (exceptions de langue d'aucun cours). */
    public ContentAdmin.Preview preview(String markdown) {
        return preview(null, markdown);
    }

    /**
     * Story #115 : contrôle d'anglais des FICHIERS livrés ({@link EnglishText} : lettres et mots étrangers,
     * proportion de mots-outils anglais, fautes courantes, mot répété, article, mélange UK/US ; exceptions du cours)
     * appliqué au cours tel qu'il est en base : titre et résumé, contenu, examen, cartes saisies en ligne.
     */
    List<String> languageIssues(Course course, CourseContent content) {
        String courseId = course.getId();
        List<String> issues = new ArrayList<>(EnglishText.issues(courseId, "title and summary",
                course.getTitle() + ". " + course.getSummary(), true));
        if (content != null) {
            issues.addAll(EnglishText.issues(courseId, "course", content.source(), false));
        }
        issues.addAll(exams.englishIssues(courseId));
        issues.addAll(recall.englishIssues(courseId));
        issues.addAll(flashcards.englishIssues(courseId));
        return issues;
    }

    /** Crée un cours NON publié, à la fin de son étape. */
    public ContentAdmin.CourseDetail create(ContentAdmin.CourseRequest request) {
        if (request == null) {
            throw ContentAdminException.invalid(ErrorCode.CONTENT_INVALID_COURSE, "id", ErrorCode.CONTENT_ID_REQUIRED);
        }
        FieldErrors errors = new FieldErrors();
        String id = request.id() == null ? "" : request.id().trim();
        if (!SLUG.matcher(id).matches()) {
            errors.put("id", ErrorCode.CONTENT_ID_FORMAT);
        } else if (courses.existsById(id) || steps.existsById(id) || contents.existsById(id)) {
            errors.put("id", ErrorCode.CONTENT_ID_USED);
        }
        Step step = validateMeta(request, errors);
        String markdown = request.markdown();
        if (markdown == null || markdown.isBlank()) {
            errors.putIfAbsent("markdown", ErrorCode.CONTENT_MARKDOWN_REQUIRED);
        }
        validateFrench(request, errors);
        failIfAny(ErrorCode.CONTENT_INVALID_COURSE, errors);
        CourseContent content = content(id, markdown);
        content.attachFrench(request.markdownFr());
        Course course = Course.online(id, step.getRoadmapId(), step.getId(), nextOrder(step),
                request.title().trim(), summaryOf(request), false, true)
                .withFrench(optional(request.titleFr()), optional(request.summaryFr()));
        courses.save(course);
        contents.save(content);
        catalog.evict();
        return detail(course);
    }

    /** Modifie un cours (publié ou non) : méta, étape (même roadmap), contenu si {@code markdown} est fourni. */
    public ContentAdmin.CourseDetail update(String courseId, ContentAdmin.CourseRequest request) {
        Course current = courses.findById(courseId).orElseThrow(CourseNotFoundException::new);
        if (request == null) {
            throw ContentAdminException.invalid(ErrorCode.CONTENT_INVALID_COURSE, "title", ErrorCode.CONTENT_TITLE_REQUIRED);
        }
        FieldErrors errors = new FieldErrors();
        Step step = validateMeta(request, errors);
        if (step != null && !step.getRoadmapId().equals(current.getRoadmapId())) {
            errors.put("stepId", ErrorCode.CONTENT_STEP_SAME_ROADMAP);
        }
        validateFrench(request, errors);
        failIfAny(ErrorCode.CONTENT_INVALID_COURSE, errors);
        CourseContent content = null;
        boolean frenchConsistent = true;
        CourseContent stored = contents.findById(courseId).orElse(null);
        String storedFrench = stored == null ? null : stored.getMarkdownText().fr();
        // Story #131 : variante française absente de la requête = inchangée ; anglais seul modifié = français gardé.
        String english = request.markdown() != null ? request.markdown() : stored == null ? null : stored.source();
        String french = request.markdownFr() != null ? blankToNull(request.markdownFr()) : storedFrench;
        boolean englishChanged = request.markdown() != null
                && !request.markdown().equals(stored == null ? null : stored.source());
        boolean frenchChanged = english != null && !java.util.Objects.equals(french, storedFrench);
        if (englishChanged || frenchChanged) {
            content = content(courseId, english).keepingFileVersions(stored);
            frenchConsistent = content.attachFrench(french);
        }
        if (content != null && current.isPublished() && onlineReviews.required()) {
            throw new ContentAdminException(409, ErrorCode.CONTENT_PUBLISHED_NEEDS_REVIEW,
                    FieldErrors.of("markdown", ErrorCode.CONTENT_PUBLISHED_NEEDS_REVIEW));
        }
        if (current.isPublished()) {
            // Story #115 : un cours publié est lu aussitôt : ses textes passent le contrôle d'anglais des fichiers.
            FieldErrors language = new FieldErrors();
            List<String> meta = EnglishText.issues(courseId, "title and summary",
                    request.title().trim() + ". " + summaryOf(request), true);
            if (!meta.isEmpty()) {
                language.put("title", ErrorCode.CONTENT_ENGLISH_REQUIRED, Map.of("detail", String.join("; ", meta)));
            }
            List<String> body = content == null ? List.of()
                    : EnglishText.issues(courseId, "course", content.source(), false);
            if (!body.isEmpty()) {
                language.put("markdown", ErrorCode.CONTENT_ENGLISH_REQUIRED, Map.of("detail", String.join("; ", body)));
            }
            // Story #131 : un cours publié ne reçoit pas de variante française divergente (elle ne serait pas servie).
            if (!frenchConsistent) {
                language.put("markdownFr", ErrorCode.CONTENT_TRANSLATION_INCONSISTENT,
                        Map.of("detail", String.join("; ", content.frenchDivergences())));
            }
            failIfAny(ErrorCode.CONTENT_INVALID_COURSE, language);
        }
        int order = step.getId().equals(current.getStepId()) ? current.getOrder() : nextOrder(step);
        Course built = Course.online(courseId, current.getRoadmapId(), step.getId(), order, request.title().trim(),
                summaryOf(request), current.isPublished(), current.isCreatedOnline()).keepingFileVersions(current);
        Course course = built.withFrench(
                request.titleFr() != null ? optional(request.titleFr()) : french(built.getTitleText()),
                request.summaryFr() != null ? optional(request.summaryFr()) : french(built.getSummaryText()));
        courses.save(course);
        if (content != null) {
            contents.save(content);
            flashcardSeeder.load(); // story #59 : cartes des points clés à jour
        }
        catalog.evict();
        return detail(course);
    }

    /**
     * Publie le cours : il devient visible des apprenants.
     *
     * @throws ContentAdminException 409 sans contenu, sans examen servi ou avec une banque de moins de
     *         {@link ExamDefinition#MIN_BANK_SIZE} questions (story #57)
     */
    public ContentAdmin.CourseDetail publish(String courseId) {
        Course current = courses.findById(courseId).orElseThrow(CourseNotFoundException::new);
        List<ContentAdmin.Blocker> blockers = blockers(courseId);
        if (!blockers.isEmpty()) {
            ContentAdmin.Blocker blocker = blockers.get(0);
            ErrorCode first = ErrorCode.valueOf(blocker.code());
            String field = first == ErrorCode.CONTENT_NO_EXAM || first == ErrorCode.CONTENT_EXAM_TOO_SMALL ? "exam"
                    : first == ErrorCode.CONTENT_NOT_REVIEWED ? "review"
                    : first == ErrorCode.CONTENT_NOT_ENGLISH ? "language"
                    : first == ErrorCode.CONTENT_TRANSLATION_INCONSISTENT ? "translation" : "markdown";
            throw new ContentAdminException(409, first, blocker.params(),
                    FieldErrors.of(field, first, blocker.params()));
        }
        return setPublished(current, true);
    }

    /** Dépublie le cours : invisible des apprenants (leur progression est conservée). */
    public ContentAdmin.CourseDetail unpublish(String courseId) {
        return setPublished(courses.findById(courseId).orElseThrow(CourseNotFoundException::new), false);
    }

    /** Supprime un cours créé en ligne et non publié, avec son contenu, son examen et ses cartes saisies en ligne. */
    public void delete(String courseId) {
        Course current = courses.findById(courseId).orElseThrow(CourseNotFoundException::new);
        if (current.isPublished()) {
            throw new ContentAdminException(409, ErrorCode.CONTENT_DELETE_PUBLISHED);
        }
        if (!current.isCreatedOnline()) {
            throw new ContentAdminException(409, ErrorCode.CONTENT_DELETE_FROM_FILES);
        }
        courses.deleteById(courseId);
        contents.deleteById(courseId);
        onlineReviews.invalidate(List.of(courseId));
        flashcards.deleteCourseCards(courseId);
        exams.deleteBank(courseId);
        recall.deleteBank(courseId);
        flashcardSeeder.load();
        catalog.evict();
    }

    private ContentAdmin.CourseDetail setPublished(Course current, boolean published) {
        Course course = Course.online(current.getId(), current.getRoadmapId(), current.getStepId(),
                current.getOrder(), current.getTitle(), current.getSummary(), published, current.isCreatedOnline())
                .keepingFileVersions(current); // story #128 : variantes françaises gardées
        courses.save(course);
        catalog.evict();
        return detail(course);
    }

    /** Raisons qui empêchent la publication (vide = publiable). */
    List<ContentAdmin.Blocker> blockers(String courseId) {
        Course course = courses.findById(courseId).orElseThrow(CourseNotFoundException::new);
        CourseContent content = contents.findById(courseId).orElse(null);
        return blockers(course, content, languageIssues(course, content));
    }

    private List<ContentAdmin.Blocker> blockers(Course course, CourseContent content, List<String> languageIssues) {
        String courseId = course.getId();
        List<ContentAdmin.Blocker> blockers = new ArrayList<>();
        boolean hasContent = content != null && !content.getSections().isEmpty();
        if (!hasContent) {
            blockers.add(ContentAdmin.Blocker.of(ErrorCode.CONTENT_NO_CONTENT, Map.of()));
        }
        int bankSize = exams.servedBankSize(courseId);
        if (bankSize == 0) {
            blockers.add(ContentAdmin.Blocker.of(ErrorCode.CONTENT_NO_EXAM, Map.of()));
        } else if (bankSize < ExamDefinition.MIN_BANK_SIZE) {
            blockers.add(ContentAdmin.Blocker.of(ErrorCode.CONTENT_EXAM_TOO_SMALL,
                    Map.of("min", ExamDefinition.MIN_BANK_SIZE)));
        }
        if (!languageIssues.isEmpty()) {
            blockers.add(ContentAdmin.Blocker.of(ErrorCode.CONTENT_NOT_ENGLISH, Map.of()));
        }
        // Story #128 : variante française divergente (choix, bonne réponse…) = bloquant ; texte absent = signalé.
        List<String> divergences = translationReport(course, content).errors();
        if (!divergences.isEmpty()) {
            blockers.add(ContentAdmin.Blocker.of(ErrorCode.CONTENT_TRANSLATION_INCONSISTENT,
                    Map.of("detail", String.join("; ", divergences))));
        }
        if (onlineReviews.required() && content != null && content.isEditedOnline()
                && onlineReviews.current(content).isEmpty()) {
            blockers.add(ContentAdmin.Blocker.of(ErrorCode.CONTENT_NOT_REVIEWED, Map.of()));
        }
        return blockers;
    }

    /**
     * Story #128 : VALIDATEUR de cohérence à la publication : examen et rappel EN BASE (choix, bonnes réponses,
     * réponses acceptées des variantes françaises) ; textes français absents du cours, du contenu, de l'examen et
     * du rappel signalés (jamais bloquants).
     */
    com.learnai.i18n.TranslationConsistency.Report translationReport(Course course, CourseContent content) {
        String key = "course:" + course.getId();
        com.learnai.i18n.TranslationConsistency.Report report = com.learnai.i18n.TranslationConsistency
                .text(key + ".title", course.getTitle(), course.getTitleText() == null ? null : course.getTitleText().fr())
                .plus(com.learnai.i18n.TranslationConsistency.text(key + ".summary", course.getSummary(),
                        course.getSummaryText() == null ? null : course.getSummaryText().fr()));
        if (content != null) {
            report = report.plus(com.learnai.i18n.TranslationConsistency.text(key + ".content", content.source(),
                    content.getMarkdownText().fr()))
                    // Story #131 : variante française saisie en ligne divergente (sections, points, code)
                    .plus(new com.learnai.i18n.TranslationConsistency.Report(content.frenchDivergences(), List.of()));
        }
        return report.plus(exams.translationReport(course.getId())).plus(recall.translationReport(course.getId()))
                .plus(flashcards.translationReport(course.getId()));
    }

    private ContentAdmin.CourseDetail detail(Course course) {
        CourseContent content = contents.findById(course.getId()).orElse(null);
        boolean hasExam = exams.hasExam(course.getId());
        boolean contentOnline = content != null && content.isEditedOnline();
        boolean pending = course.getPendingFileSha256() != null
                || (content != null && content.getPendingFileSha256() != null);
        List<String> languageIssues = languageIssues(course, content);
        List<ContentAdmin.Blocker> blockers = blockers(course, content, languageIssues);
        return new ContentAdmin.CourseDetail(course.getId(), course.getRoadmapId(), course.getStepId(),
                course.getOrder(), course.getTitle(), course.getSummary(), course.isPublished(),
                course.isCreatedOnline(), course.isEditedOnline(), content == null ? "" : content.source(),
                content != null && !content.getSections().isEmpty(), hasExam,
                blockers.stream().map(ContentAdmin.Blocker::message).toList(), pending,
                !course.isCreatedOnline() && (course.isEditedOnline() || contentOnline),
                content == null ? null : OnlineCourseReviews.fingerprint(content), reviewOf(course, content),
                onlineReviews.required(), languageIssues, blockers, translationReport(course, content).missing(),
                french(course.getTitleText()), french(course.getSummaryText()),
                content == null ? null : content.getMarkdownText().fr());
    }

    /** Relecture de la version actuelle : en ligne pour un contenu géré en ligne, sinon registre des fichiers. */
    private ContentAdmin.ReviewView reviewOf(Course course, CourseContent content) {
        if (content != null && content.isEditedOnline()) {
            return onlineReviews.current(content)
                    .map(r -> new ContentAdmin.ReviewView("ONLINE", CourseReviews.Kind.HUMAN.name(), r.reviewer(),
                            r.reviewedAt()))
                    .orElse(new ContentAdmin.ReviewView("ONLINE", CourseReviews.Kind.NOT_REVIEWED.name(), null, null));
        }
        return new ContentAdmin.ReviewView("FILES", fileReviews.of(course.getId()).kind().name(), null, null);
    }

    // ---------------------------------------------------------------- relecture et contrôle rédactionnel (#114)

    /**
     * Story #114 : enregistre la relecture HUMAINE de la version actuelle d'un cours dont le contenu est géré en ligne
     * ({@code reviewer} = email de l'administrateur). Les six points sont exigés.
     *
     * @throws ContentAdminException 409 contenu des fichiers (registre) ou version affichée périmée ; 400 point manquant
     */
    public ContentAdmin.CourseDetail review(String courseId, ContentAdmin.ReviewRequest request, String reviewer) {
        Course course = courses.findById(courseId).orElseThrow(CourseNotFoundException::new);
        CourseContent content = contents.findById(courseId).orElse(null);
        if (content == null || !content.isEditedOnline()) {
            throw new ContentAdminException(409, ErrorCode.CONTENT_REVIEW_FROM_FILES);
        }
        if (request == null || !OnlineCourseReviews.fingerprint(content).equals(request.contentSha256())) {
            throw new ContentAdminException(409, ErrorCode.CONTENT_REVIEW_STALE);
        }
        List<String> checked = request.checked() == null ? List.of() : request.checked();
        List<String> missing = OnlineCourseReviews.CHECKLIST.stream().filter(p -> !checked.contains(p)).toList();
        if (!missing.isEmpty()) {
            throw ContentAdminException.invalid(ErrorCode.CONTENT_INVALID_REVIEW, "checked",
                    ErrorCode.CONTENT_REVIEW_INCOMPLETE, Map.of("points", String.join(", ", missing)));
        }
        onlineReviews.record(content, reviewer, OnlineCourseReviews.CHECKLIST);
        return detail(course);
    }

    /** Story #114 : export du cours (Markdown + examen au format des fichiers) pour LanguageTool. */
    public ContentAdmin.Export export(String courseId) {
        courses.findById(courseId).orElseThrow(CourseNotFoundException::new);
        String markdown = contents.findById(courseId).map(CourseContent::source).orElse("");
        ExamBankAdmin.BankView bank = exams.view(courseId);
        return new ContentAdmin.Export(courseId, markdown,
                Map.of("courseId", courseId, "questions", bank.questions()));
    }

    // ---------------------------------------------------------------- rendre la main aux fichiers (#114)

    /**
     * Story #114 : rend un cours des fichiers à sa version LIVRÉE : méta et rang (fichier de roadmap), contenu
     * (Markdown) ; il redevient publié comme tout cours des fichiers. Story #115 : reprise COMPLÈTE : l'examen redevient
     * exactement le fichier livré ({@link ExamBankSeeder#revertCourseToFile} : questions retirées remises, questions
     * modifiées en base remises dans leur version livrée, questions saisies en ligne retirées ; tout est journalisé)
     * et les flashcards saisies en ligne du cours sont supprimées ; la relecture en ligne est oubliée (le registre
     * livré s'applique de nouveau).
     *
     * @throws ContentAdminException 409 cours créé en ligne ou absent des fichiers livrés
     */
    public ContentAdmin.CourseDetail revert(String courseId) {
        Course current = courses.findById(courseId).orElseThrow(CourseNotFoundException::new);
        if (current.isCreatedOnline()) {
            throw new ContentAdminException(409, ErrorCode.CONTENT_REVERT_CREATED_ONLINE);
        }
        RoadmapDefinition definition = definitionWith(d -> d.steps().stream()
                .anyMatch(s -> s.courses().stream().anyMatch(c -> c.id().equals(courseId))));
        try {
            courses.save(current.revertedToFile());
            contentSeeder.revertToFile(courseId);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        roadmapSeeder.load(definition);
        onlineReviews.invalidate(List.of(courseId));
        examSeeder.revertCourseToFile(courseId);
        recall.revertCourseToFile(courseId, null);
        flashcards.deleteCourseCards(courseId);
        flashcardSeeder.load();
        return detail(courses.findById(courseId).orElseThrow(CourseNotFoundException::new));
    }

    /**
     * Story #114 : rend une étape des fichiers à sa version livrée (titre, description, prérequis, rang) ; ses cours
     * ne changent pas.
     *
     * @throws ContentAdminException 404 inconnue ; 409 créée en ligne ou absente des fichiers livrés
     */
    public ContentAdmin.StepItem revertStep(String stepId) {
        Step current = steps.findById(stepId)
                .orElseThrow(() -> new ContentAdminException(404, ErrorCode.CONTENT_STEP_NOT_FOUND));
        if (current.isCreatedOnline()) {
            throw new ContentAdminException(409, ErrorCode.CONTENT_REVERT_CREATED_ONLINE);
        }
        RoadmapDefinition definition = definitionWith(d -> d.steps().stream().anyMatch(s -> s.id().equals(stepId)));
        steps.save(current.revertedToFile());
        roadmapSeeder.load(definition);
        return item(steps.findById(stepId).orElseThrow());
    }

    private RoadmapDefinition definitionWith(java.util.function.Predicate<RoadmapDefinition> containing) {
        try {
            return roadmapSeeder.readAll().stream().filter(containing).findFirst()
                    .orElseThrow(() -> new ContentAdminException(409, ErrorCode.CONTENT_REVERT_NOT_IN_FILES));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Step validateMeta(ContentAdmin.CourseRequest request, FieldErrors errors) {
        if (request.title() == null || request.title().isBlank() || request.title().trim().length() > MAX_TITLE_LENGTH) {
            errors.put("title", ErrorCode.CONTENT_TITLE_LENGTH, Map.of("max", MAX_TITLE_LENGTH));
        }
        if (request.summary() != null && request.summary().length() > MAX_TEXT_LENGTH) {
            errors.put("summary", ErrorCode.CONTENT_TEXT_TOO_LONG, Map.of("max", MAX_TEXT_LENGTH));
        }
        Step step = request.stepId() == null ? null : steps.findById(request.stepId()).orElse(null);
        if (step == null) {
            errors.put("stepId", ErrorCode.CONTENT_STEP_UNKNOWN);
        }
        return step;
    }

    /** Contenu saisi en ligne (validé) ; l'appelant reprend le suivi de fichier du contenu remplacé. */
    private CourseContent content(String courseId, String markdown) {
        split(courseId, markdown); // 400 lisible avant toute écriture
        return CourseContent.of(courseId, markdown, true);
    }

    private static List<CourseSection> split(String courseId, String markdown) {
        if (markdown == null || markdown.isBlank()) {
            throw ContentAdminException.invalid(ErrorCode.CONTENT_INVALID_COURSE, "markdown",
                    ErrorCode.CONTENT_MARKDOWN_REQUIRED);
        }
        try {
            List<CourseSection> sections = CourseMarkdown.split(courseId, markdown);
            CourseMarkdown.lessonSummary(courseId, markdown); // story #41 : résumé de leçon obligatoire
            return sections;
        } catch (IllegalArgumentException e) {
            throw ContentAdminException.rejected(ErrorCode.CONTENT_INVALID_COURSE, "markdown", e.getMessage());
        }
    }

    private int nextOrder(Step step) {
        return courses.findByRoadmapIdOrderByOrderAsc(step.getRoadmapId()).stream()
                .filter(c -> step.getId().equals(c.getStepId())).mapToInt(Course::getOrder).max().orElse(0) + 1;
    }

    /** Variantes françaises d'un cours : mêmes limites que l'anglais (story #131). */
    private static void validateFrench(ContentAdmin.CourseRequest request, FieldErrors errors) {
        if (request.titleFr() != null && request.titleFr().trim().length() > MAX_TITLE_LENGTH) {
            errors.put("titleFr", ErrorCode.CONTENT_TITLE_LENGTH, Map.of("max", MAX_TITLE_LENGTH));
        }
        if (request.summaryFr() != null && request.summaryFr().length() > MAX_TEXT_LENGTH) {
            errors.put("summaryFr", ErrorCode.CONTENT_TEXT_TOO_LONG, Map.of("max", MAX_TEXT_LENGTH));
        }
    }

    private static String french(com.learnai.i18n.LocalizedText text) {
        return text == null ? null : text.fr();
    }

    /** Markdown saisi tel quel ; vide = absent. */
    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    /** Variante saisie : espaces retirés, vide = absente. */
    private static String optional(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String summaryOf(ContentAdmin.CourseRequest request) {
        return request.summary() == null ? "" : request.summary().trim();
    }

    // ---------------------------------------------------------------- étapes

    /** Crée une étape à la fin de la roadmap (masquée des apprenants tant qu'elle n'a aucun cours publié). */
    public ContentAdmin.StepItem createStep(ContentAdmin.StepRequest request) {
        if (request == null) {
            throw ContentAdminException.invalid(ErrorCode.CONTENT_INVALID_STEP, "id", ErrorCode.CONTENT_ID_REQUIRED);
        }
        FieldErrors errors = new FieldErrors();
        String id = request.id() == null ? "" : request.id().trim();
        if (!SLUG.matcher(id).matches()) {
            errors.put("id", ErrorCode.CONTENT_ID_FORMAT);
        } else if (steps.existsById(id) || courses.existsById(id)) {
            errors.put("id", ErrorCode.CONTENT_ID_USED);
        }
        String roadmapId = request.roadmapId() == null || request.roadmapId().isBlank()
                ? RoadmapService.DEFAULT_ROADMAP_ID : request.roadmapId();
        if (!roadmaps.existsById(roadmapId)) {
            errors.put("roadmapId", ErrorCode.CONTENT_ROADMAP_UNKNOWN);
        }
        validateStepText(request, errors);
        failIfAny(ErrorCode.CONTENT_INVALID_STEP, errors);
        List<Step> existing = steps.findByRoadmapIdOrderByOrderAsc(roadmapId);
        int order = existing.stream().mapToInt(Step::getOrder).max().orElse(0) + 1;
        Step step = Step.online(id, roadmapId, order, request.title().trim(), descriptionOf(request),
                request.prerequisites(), true)
                .withFrench(optional(request.titleFr()), optional(request.descriptionFr()));
        List<Step> all = new ArrayList<>(existing);
        all.add(step);
        checkGraph(all);
        steps.save(step);
        catalog.evict();
        return item(step);
    }

    /** Modifie titre, description et prérequis d'une étape. */
    public ContentAdmin.StepItem updateStep(String stepId, ContentAdmin.StepRequest request) {
        Step current = steps.findById(stepId)
                .orElseThrow(() -> new ContentAdminException(404, ErrorCode.CONTENT_STEP_NOT_FOUND));
        if (request == null) {
            throw ContentAdminException.invalid(ErrorCode.CONTENT_INVALID_STEP, "title", ErrorCode.CONTENT_TITLE_REQUIRED);
        }
        FieldErrors errors = new FieldErrors();
        validateStepText(request, errors);
        failIfAny(ErrorCode.CONTENT_INVALID_STEP, errors);
        Step built = Step.online(stepId, current.getRoadmapId(), current.getOrder(), request.title().trim(),
                descriptionOf(request), request.prerequisites(), current.isCreatedOnline())
                .keepingFileVersions(current).keepingPublication(current); // story #153
        Step step = built.withFrench(
                request.titleFr() != null ? optional(request.titleFr()) : french(built.getTitleText()),
                request.descriptionFr() != null ? optional(request.descriptionFr()) : french(built.getDescriptionText()));
        List<Step> all = new ArrayList<>(steps.findByRoadmapIdOrderByOrderAsc(current.getRoadmapId()).stream()
                .map(s -> s.getId().equals(stepId) ? step : s).toList());
        checkGraph(all);
        steps.save(step);
        catalog.evict();
        return item(step);
    }

    /** Supprime une étape créée en ligne, sans cours, qu'aucune étape ne requiert explicitement. */
    public void deleteStep(String stepId) {
        Step current = steps.findById(stepId)
                .orElseThrow(() -> new ContentAdminException(404, ErrorCode.CONTENT_STEP_NOT_FOUND));
        if (!current.isCreatedOnline()) {
            throw new ContentAdminException(409, ErrorCode.CONTENT_STEP_FROM_FILES);
        }
        if (courses.findByRoadmapIdOrderByOrderAsc(current.getRoadmapId()).stream()
                .anyMatch(c -> stepId.equals(c.getStepId()))) {
            throw new ContentAdminException(409, ErrorCode.CONTENT_STEP_HAS_COURSES);
        }
        List<Step> others = steps.findByRoadmapIdOrderByOrderAsc(current.getRoadmapId()).stream()
                .filter(s -> !s.getId().equals(stepId)).toList();
        if (others.stream().anyMatch(s -> s.getPrerequisites() != null && s.getPrerequisites().contains(stepId))) {
            throw new ContentAdminException(409, ErrorCode.CONTENT_STEP_REQUIRED);
        }
        steps.deleteById(stepId);
        catalog.evict();
    }

    private ContentAdmin.StepItem item(Step s) {
        // Story #153 : état de publication calculé (cours de l'étape relus) ; la liste des cours reste vide.
        RoadmapCatalog.ModulePublication publication = RoadmapCatalog.publicationOf(s, stepCourses(s));
        return new ContentAdmin.StepItem(s.getId(), s.getOrder(), s.getTitle(), s.getDescription(),
                s.getPrerequisites(), s.isCreatedOnline(), s.isEditedOnline(),
                publication != RoadmapCatalog.ModulePublication.PUBLISHED, List.of(),
                s.getPendingFileSha256() != null, !s.isCreatedOnline() && s.isEditedOnline(),
                french(s.getTitleText()), french(s.getDescriptionText()), s.isPublished(), publication.name());
    }

    private List<Course> stepCourses(Step s) {
        return courses.findByRoadmapIdOrderByOrderAsc(s.getRoadmapId()).stream()
                .filter(c -> s.getId().equals(c.getStepId())).toList();
    }

    /**
     * Story #153 : publie le MODULE (étape) : visible des apprenants dès qu'il a un cours publié. Déjà publié =
     * sans effet. @throws ContentAdminException 404 inconnu ; 409 {@code CONTENT_STEP_NOT_PUBLISHABLE} si aucun de
     * ses cours n'est publié (un module vide de leçons publiées ne serait de toute façon pas visible)
     */
    public ContentAdmin.StepItem publishStep(String stepId) {
        Step current = steps.findById(stepId)
                .orElseThrow(() -> new ContentAdminException(404, ErrorCode.CONTENT_STEP_NOT_FOUND));
        if (current.isPublished()) {
            return item(current);
        }
        if (stepCourses(current).stream().noneMatch(Course::isPublished)) {
            throw new ContentAdminException(409, ErrorCode.CONTENT_STEP_NOT_PUBLISHABLE);
        }
        return savePublication(current, true);
    }

    /**
     * Story #153 : retire le MODULE : masqué des apprenants avec tous ses cours (404 côté apprenant ; progression,
     * tentatives et cartes conservées), les prérequis qui le désignent sont ignorés ; ses cours gardent leur propre
     * publication. @throws ContentAdminException 404 inconnu
     */
    public ContentAdmin.StepItem unpublishStep(String stepId) {
        Step current = steps.findById(stepId)
                .orElseThrow(() -> new ContentAdminException(404, ErrorCode.CONTENT_STEP_NOT_FOUND));
        if (!current.isPublished()) {
            return item(current);
        }
        return savePublication(current, false);
    }

    private ContentAdmin.StepItem savePublication(Step current, boolean published) {
        Step step = current.withPublished(published);
        steps.save(step);
        catalog.evict();
        return item(step);
    }

    private static void validateStepText(ContentAdmin.StepRequest request, FieldErrors errors) {
        if (request.title() == null || request.title().isBlank() || request.title().trim().length() > MAX_TITLE_LENGTH) {
            errors.put("title", ErrorCode.CONTENT_TITLE_LENGTH, Map.of("max", MAX_TITLE_LENGTH));
        }
        if (request.description() != null && request.description().length() > MAX_TEXT_LENGTH) {
            errors.put("description", ErrorCode.CONTENT_TEXT_TOO_LONG, Map.of("max", MAX_TEXT_LENGTH));
        }
        if (request.titleFr() != null && request.titleFr().trim().length() > MAX_TITLE_LENGTH) {
            errors.put("titleFr", ErrorCode.CONTENT_TITLE_LENGTH, Map.of("max", MAX_TITLE_LENGTH));
        }
        if (request.descriptionFr() != null && request.descriptionFr().length() > MAX_TEXT_LENGTH) {
            errors.put("descriptionFr", ErrorCode.CONTENT_TEXT_TOO_LONG, Map.of("max", MAX_TEXT_LENGTH));
        }
        if (request.prerequisites() != null && new HashSet<>(request.prerequisites()).size()
                != request.prerequisites().size()) {
            errors.put("prerequisites", ErrorCode.CONTENT_PREREQUISITE_ONCE);
        }
    }

    private static void checkGraph(List<Step> all) {
        try {
            PrerequisiteGraph.of(all);
        } catch (IllegalArgumentException e) {
            throw ContentAdminException.rejected(ErrorCode.CONTENT_INVALID_STEP, "prerequisites", e.getMessage());
        }
    }

    private static String descriptionOf(ContentAdmin.StepRequest request) {
        return request.description() == null ? "" : request.description().trim();
    }

    private static void failIfAny(ErrorCode code, FieldErrors errors) {
        if (!errors.isEmpty()) {
            throw new ContentAdminException(400, code, errors);
        }
    }
}
