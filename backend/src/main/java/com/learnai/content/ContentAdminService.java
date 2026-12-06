package com.learnai.content;

import com.learnai.course.CourseContent;
import com.learnai.course.CourseContentRepository;
import com.learnai.course.CourseMarkdown;
import com.learnai.course.CourseNotFoundException;
import com.learnai.course.CourseSection;
import com.learnai.exam.ExamBankAdmin;
import com.learnai.flashcard.FlashcardAdminService;
import com.learnai.flashcard.FlashcardSeeder;
import com.learnai.roadmap.ContentAdminException;
import com.learnai.roadmap.Course;
import com.learnai.roadmap.CourseRepository;
import com.learnai.roadmap.PrerequisiteGraph;
import com.learnai.roadmap.Roadmap;
import com.learnai.roadmap.RoadmapCatalog;
import com.learnai.roadmap.RoadmapNotFoundException;
import com.learnai.roadmap.RoadmapRepository;
import com.learnai.roadmap.RoadmapService;
import com.learnai.roadmap.Step;
import com.learnai.roadmap.StepRepository;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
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
 *   <li>un cours ne peut être publié QUE s'il a un contenu et un examen servi ({@link ExamBankAdmin#hasExam}) ;</li>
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

    public ContentAdminService(RoadmapRepository roadmaps, StepRepository steps, CourseRepository courses,
                               CourseContentRepository contents, ExamBankAdmin exams,
                               FlashcardAdminService flashcards, FlashcardSeeder flashcardSeeder,
                               RoadmapCatalog catalog) {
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
        List<ContentAdmin.StepItem> items = stepList.stream().map(s -> new ContentAdmin.StepItem(s.getId(),
                s.getOrder(), s.getTitle(), s.getDescription(), s.getPrerequisites(), s.isCreatedOnline(),
                s.isEditedOnline(), !visible.contains(s.getId()),
                byStep.getOrDefault(s.getId(), List.of()).stream().sorted(Comparator.comparingInt(Course::getOrder))
                        .map(c -> new ContentAdmin.CourseItem(c.getId(), c.getOrder(), c.getTitle(), c.getSummary(),
                                c.isPublished(), c.isCreatedOnline(), c.isEditedOnline(), exams.hasExam(c.getId())))
                        .toList())).toList();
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

    /** Aperçu du Markdown (rien n'est écrit). @throws ContentAdminException Markdown invalide (400) */
    public ContentAdmin.Preview preview(String markdown) {
        List<CourseSection> sections = split("preview", markdown);
        return new ContentAdmin.Preview(sections, CourseMarkdown.totalMinutes(sections),
                CourseMarkdown.practiceMinutes(sections));
    }

    /** Crée un cours NON publié, à la fin de son étape. */
    public ContentAdmin.CourseDetail create(ContentAdmin.CourseRequest request) {
        if (request == null) {
            throw ContentAdminException.invalid(ContentAdminException.INVALID_COURSE, "id", "The id is required.");
        }
        Map<String, String> errors = new LinkedHashMap<>();
        String id = request.id() == null ? "" : request.id().trim();
        if (!SLUG.matcher(id).matches()) {
            errors.put("id", "Use 2 to 63 lowercase letters, digits and hyphens.");
        } else if (courses.existsById(id) || steps.existsById(id) || contents.existsById(id)) {
            errors.put("id", "This id is already used.");
        }
        Step step = validateMeta(request, errors);
        String markdown = request.markdown();
        if (markdown == null || markdown.isBlank()) {
            errors.putIfAbsent("markdown", "The course content is required.");
        }
        failIfAny(ContentAdminException.INVALID_COURSE, errors);
        CourseContent content = content(id, markdown);
        Course course = Course.online(id, step.getRoadmapId(), step.getId(), nextOrder(step),
                request.title().trim(), summaryOf(request), false, true);
        courses.save(course);
        contents.save(content);
        catalog.evict();
        return detail(course);
    }

    /** Modifie un cours (publié ou non) : méta, étape (même roadmap), contenu si {@code markdown} est fourni. */
    public ContentAdmin.CourseDetail update(String courseId, ContentAdmin.CourseRequest request) {
        Course current = courses.findById(courseId).orElseThrow(CourseNotFoundException::new);
        if (request == null) {
            throw ContentAdminException.invalid(ContentAdminException.INVALID_COURSE, "title", "The title is required.");
        }
        Map<String, String> errors = new LinkedHashMap<>();
        Step step = validateMeta(request, errors);
        if (step != null && !step.getRoadmapId().equals(current.getRoadmapId())) {
            errors.put("stepId", "Choose a step of the same roadmap.");
        }
        failIfAny(ContentAdminException.INVALID_COURSE, errors);
        CourseContent content = null;
        if (request.markdown() != null) {
            String source = contents.findById(courseId).map(CourseContent::source).orElse(null);
            if (!request.markdown().equals(source)) {
                content = content(courseId, request.markdown());
            }
        }
        int order = step.getId().equals(current.getStepId()) ? current.getOrder() : nextOrder(step);
        Course course = Course.online(courseId, current.getRoadmapId(), step.getId(), order, request.title().trim(),
                summaryOf(request), current.isPublished(), current.isCreatedOnline());
        courses.save(course);
        if (content != null) {
            contents.save(content);
        }
        catalog.evict();
        return detail(course);
    }

    /**
     * Publie le cours : il devient visible des apprenants.
     *
     * @throws ContentAdminException 409 sans contenu ou sans examen servi
     */
    public ContentAdmin.CourseDetail publish(String courseId) {
        Course current = courses.findById(courseId).orElseThrow(CourseNotFoundException::new);
        List<String> blockers = blockers(courseId);
        if (!blockers.isEmpty()) {
            throw new ContentAdminException(409, blockers.get(0),
                    Map.of(blockers.contains(ContentAdminException.NO_EXAM) ? "exam" : "markdown", blockers.get(0)));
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
            throw new ContentAdminException(409, ContentAdminException.DELETE_PUBLISHED);
        }
        if (!current.isCreatedOnline()) {
            throw new ContentAdminException(409, ContentAdminException.DELETE_FROM_FILES);
        }
        courses.deleteById(courseId);
        contents.deleteById(courseId);
        flashcards.deleteCourseCards(courseId);
        exams.deleteBank(courseId);
        flashcardSeeder.load();
        catalog.evict();
    }

    private ContentAdmin.CourseDetail setPublished(Course current, boolean published) {
        Course course = Course.online(current.getId(), current.getRoadmapId(), current.getStepId(),
                current.getOrder(), current.getTitle(), current.getSummary(), published, current.isCreatedOnline());
        courses.save(course);
        catalog.evict();
        return detail(course);
    }

    /** Raisons qui empêchent la publication (vide = publiable). */
    List<String> blockers(String courseId) {
        List<String> blockers = new ArrayList<>();
        boolean hasContent = contents.findById(courseId).map(c -> !c.getSections().isEmpty()).orElse(false);
        if (!hasContent) {
            blockers.add(ContentAdminException.NO_CONTENT);
        }
        if (!exams.hasExam(courseId)) {
            blockers.add(ContentAdminException.NO_EXAM);
        }
        return blockers;
    }

    private ContentAdmin.CourseDetail detail(Course course) {
        CourseContent content = contents.findById(course.getId()).orElse(null);
        boolean hasExam = exams.hasExam(course.getId());
        return new ContentAdmin.CourseDetail(course.getId(), course.getRoadmapId(), course.getStepId(),
                course.getOrder(), course.getTitle(), course.getSummary(), course.isPublished(),
                course.isCreatedOnline(), course.isEditedOnline(), content == null ? "" : content.source(),
                content != null && !content.getSections().isEmpty(), hasExam, blockers(course.getId()));
    }

    private Step validateMeta(ContentAdmin.CourseRequest request, Map<String, String> errors) {
        if (request.title() == null || request.title().isBlank() || request.title().trim().length() > MAX_TITLE_LENGTH) {
            errors.put("title", "Enter a title of 1 to " + MAX_TITLE_LENGTH + " characters.");
        }
        if (request.summary() != null && request.summary().length() > MAX_TEXT_LENGTH) {
            errors.put("summary", "At most " + MAX_TEXT_LENGTH + " characters.");
        }
        Step step = request.stepId() == null ? null : steps.findById(request.stepId()).orElse(null);
        if (step == null) {
            errors.put("stepId", "Choose an existing step.");
        }
        return step;
    }

    private CourseContent content(String courseId, String markdown) {
        split(courseId, markdown); // 400 lisible avant toute écriture
        return CourseContent.of(courseId, markdown, true);
    }

    private static List<CourseSection> split(String courseId, String markdown) {
        if (markdown == null || markdown.isBlank()) {
            throw ContentAdminException.invalid(ContentAdminException.INVALID_COURSE, "markdown",
                    "The course content is required.");
        }
        try {
            return CourseMarkdown.split(courseId, markdown);
        } catch (IllegalArgumentException e) {
            throw ContentAdminException.invalid(ContentAdminException.INVALID_COURSE, "markdown", e.getMessage());
        }
    }

    private int nextOrder(Step step) {
        return courses.findByRoadmapIdOrderByOrderAsc(step.getRoadmapId()).stream()
                .filter(c -> step.getId().equals(c.getStepId())).mapToInt(Course::getOrder).max().orElse(0) + 1;
    }

    private static String summaryOf(ContentAdmin.CourseRequest request) {
        return request.summary() == null ? "" : request.summary().trim();
    }

    // ---------------------------------------------------------------- étapes

    /** Crée une étape à la fin de la roadmap (masquée des apprenants tant qu'elle n'a aucun cours publié). */
    public ContentAdmin.StepItem createStep(ContentAdmin.StepRequest request) {
        if (request == null) {
            throw ContentAdminException.invalid(ContentAdminException.INVALID_STEP, "id", "The id is required.");
        }
        Map<String, String> errors = new LinkedHashMap<>();
        String id = request.id() == null ? "" : request.id().trim();
        if (!SLUG.matcher(id).matches()) {
            errors.put("id", "Use 2 to 63 lowercase letters, digits and hyphens.");
        } else if (steps.existsById(id) || courses.existsById(id)) {
            errors.put("id", "This id is already used.");
        }
        String roadmapId = request.roadmapId() == null || request.roadmapId().isBlank()
                ? RoadmapService.DEFAULT_ROADMAP_ID : request.roadmapId();
        if (!roadmaps.existsById(roadmapId)) {
            errors.put("roadmapId", "Unknown roadmap.");
        }
        validateStepText(request, errors);
        failIfAny(ContentAdminException.INVALID_STEP, errors);
        List<Step> existing = steps.findByRoadmapIdOrderByOrderAsc(roadmapId);
        int order = existing.stream().mapToInt(Step::getOrder).max().orElse(0) + 1;
        Step step = Step.online(id, roadmapId, order, request.title().trim(), descriptionOf(request),
                request.prerequisites(), true);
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
                .orElseThrow(() -> new ContentAdminException(404, ContentAdminException.STEP_NOT_FOUND));
        if (request == null) {
            throw ContentAdminException.invalid(ContentAdminException.INVALID_STEP, "title", "The title is required.");
        }
        Map<String, String> errors = new LinkedHashMap<>();
        validateStepText(request, errors);
        failIfAny(ContentAdminException.INVALID_STEP, errors);
        Step step = Step.online(stepId, current.getRoadmapId(), current.getOrder(), request.title().trim(),
                descriptionOf(request), request.prerequisites(), current.isCreatedOnline());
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
                .orElseThrow(() -> new ContentAdminException(404, ContentAdminException.STEP_NOT_FOUND));
        if (!current.isCreatedOnline()) {
            throw new ContentAdminException(409, ContentAdminException.STEP_FROM_FILES);
        }
        if (courses.findByRoadmapIdOrderByOrderAsc(current.getRoadmapId()).stream()
                .anyMatch(c -> stepId.equals(c.getStepId()))) {
            throw new ContentAdminException(409, ContentAdminException.STEP_HAS_COURSES);
        }
        List<Step> others = steps.findByRoadmapIdOrderByOrderAsc(current.getRoadmapId()).stream()
                .filter(s -> !s.getId().equals(stepId)).toList();
        if (others.stream().anyMatch(s -> s.getPrerequisites() != null && s.getPrerequisites().contains(stepId))) {
            throw new ContentAdminException(409, ContentAdminException.STEP_REQUIRED);
        }
        steps.deleteById(stepId);
        catalog.evict();
    }

    private ContentAdmin.StepItem item(Step s) {
        return new ContentAdmin.StepItem(s.getId(), s.getOrder(), s.getTitle(), s.getDescription(),
                s.getPrerequisites(), s.isCreatedOnline(), s.isEditedOnline(), false, List.of());
    }

    private static void validateStepText(ContentAdmin.StepRequest request, Map<String, String> errors) {
        if (request.title() == null || request.title().isBlank() || request.title().trim().length() > MAX_TITLE_LENGTH) {
            errors.put("title", "Enter a title of 1 to " + MAX_TITLE_LENGTH + " characters.");
        }
        if (request.description() != null && request.description().length() > MAX_TEXT_LENGTH) {
            errors.put("description", "At most " + MAX_TEXT_LENGTH + " characters.");
        }
        if (request.prerequisites() != null && new HashSet<>(request.prerequisites()).size()
                != request.prerequisites().size()) {
            errors.put("prerequisites", "Each prerequisite only once.");
        }
    }

    private static void checkGraph(List<Step> all) {
        try {
            PrerequisiteGraph.of(all);
        } catch (IllegalArgumentException e) {
            throw ContentAdminException.invalid(ContentAdminException.INVALID_STEP, "prerequisites", e.getMessage());
        }
    }

    private static String descriptionOf(ContentAdmin.StepRequest request) {
        return request.description() == null ? "" : request.description().trim();
    }

    private static void failIfAny(String message, Map<String, String> errors) {
        if (!errors.isEmpty()) {
            throw new ContentAdminException(400, message, errors);
        }
    }
}
