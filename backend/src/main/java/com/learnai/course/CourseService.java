package com.learnai.course;

import com.learnai.glossary.GlossaryCatalog;
import com.learnai.glossary.GlossaryResponse;
import com.learnai.roadmap.RoadmapResponse;
import com.learnai.roadmap.RoadmapResponse.CourseView;
import com.learnai.roadmap.RoadmapResponse.StepView;
import com.learnai.roadmap.RoadmapService;
import com.learnai.roadmap.Status;
import java.time.Clock;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import java.util.function.Function;
import org.springframework.stereotype.Service;

/** Contrôle d'accès aux cours : s'appuie sur les règles de déblocage de {@link RoadmapService#build}. */
@Service
public class CourseService {

    private final RoadmapService roadmapService;
    private final CourseContentRepository contentRepository;
    private final CourseReadingService readingService;
    private final CourseReviews reviews;
    private final MongoTemplate mongo;
    private final LearnerCoursePositions positions;
    private final OnlineCourseReviews onlineReviews;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final GlossaryCatalog glossary;

    public CourseService(RoadmapService roadmapService, CourseContentRepository contentRepository,
                         CourseReadingService readingService, CourseReviews reviews, MongoTemplate mongo,
                         LearnerCoursePositions positions, OnlineCourseReviews onlineReviews,
                         ApplicationEventPublisher events, Clock clock, GlossaryCatalog glossary) {
        this.glossary = glossary;
        this.events = events;
        this.clock = clock;
        this.onlineReviews = onlineReviews;
        this.positions = positions;
        this.reviews = reviews;
        this.mongo = mongo;
        this.roadmapService = roadmapService;
        this.contentRepository = contentRepository;
        this.readingService = readingService;
    }

    /**
     * Renvoie le cours et ses sections s'il est accessible à l'apprenant (le contenu n'est lu qu'après le
     * contrôle d'accès), avec les sections déjà lues par l'apprenant et sa position de lecture (story #55 :
     * dernière section ouverte, 1 lecture de {@code course_progress}).
     *
     * Le cours est cherché dans la roadmap qui le contient ({@link RoadmapService#roadmapForCourse}).
     *
     * @throws CourseNotFoundException cours inconnu
     * @throws CourseLockedException   cours verrouillé (modules prérequis non validés)
     */
    public CourseResponse courseFor(String userId, String courseId) {
        CourseContent[] content = new CourseContent[1];
        CourseResponse response = find(roadmapService.roadmapForCourse(userId, courseId), courseId, id -> {
            content[0] = contentRepository.findById(id).orElse(null);
            return content[0] == null ? List.of() : content[0].servedSections(); // story #128 : langue servie
        });
        // Story #126 : contenu envoyé (interface ou appel direct) => un rappel « livre fermé » démarré ne l'est plus.
        events.publishEvent(new CourseContentServed(userId, courseId, clock.instant()));
        return response.withReadSections(readingService.readSections(userId, courseId))
                .withReview(reviewOf(courseId, content[0]))
                .withLessonSummary(content[0] == null ? List.of() : content[0].servedLessonSummary())
                .withPosition(positions.position(userId, courseId))
                .withGlossary(glossaryTerms(response, content[0]));
    }

    /** Story #60 : termes du glossaire employés dans le texte servi du cours (définitions anglaises). */
    private List<GlossaryResponse.Term> glossaryTerms(CourseResponse response, CourseContent content) {
        if (content == null) {
            return List.of();
        }
        List<String> texts = new java.util.ArrayList<>();
        response.sections().forEach(s -> {
            texts.add(s.markdown());
            texts.addAll(s.keyTakeaways());
        });
        texts.addAll(content.servedLessonSummary());
        // Story #145 : leçon servie en français => le terme français est surligné aussi (pas seulement l'annotation).
        boolean french = com.learnai.i18n.ContentLocale.language() == com.learnai.i18n.ContentLanguage.FR;
        return glossary.termsInLesson(response.id(), texts, french).stream()
                .map(e -> GlossaryResponse.Term.inEnglish(e, french)).toList();
    }

    /**
     * Story #114 : contenu géré EN LIGNE => relecture en ligne ({@link OnlineCourseReviews}, 1 lecture) ; sinon le
     * registre livré (la relecture d'un fichier ne vaut pas pour un contenu modifié en ligne).
     */
    private CourseReviews.Review reviewOf(String courseId, CourseContent content) {
        return content != null && content.isEditedOnline() ? onlineReviews.of(content) : reviews.of(courseId);
    }

    /**
     * Récapitulatif du cours (story #94) : même contrôle d'accès que {@link #courseFor} (404/403), puis seulement
     * les titres et points clés des sections et le résumé de la leçon (story #41), lus par projection (le Markdown n'est pas chargé).
     *
     * @throws CourseNotFoundException cours inconnu
     * @throws CourseLockedException   cours verrouillé
     */
    public CourseTakeaways takeawaysFor(String userId, String courseId) {
        AccessibleCourse access = requireAccessible(roadmapService.roadmapForCourse(userId, courseId), courseId);
        CourseView course = access.course();
        Document content = takeawaysOf(course.id());
        events.publishEvent(new CourseContentServed(userId, courseId, clock.instant()));
        return new CourseTakeaways(course.id(), access.step().id(), access.step().title(), course.order(),
                course.title(), course.status(),
                content == null ? List.of() : takeaways(course.id(), content.getList("sections", Document.class, List.of())),
                readingService.readSections(userId, courseId),
                content == null ? List.of() : com.learnai.i18n.ContentLocale.texts("course:" + course.id()
                        + ".lessonSummary", stored(content.get("lessonSummary"))));
    }

    /** Projection du contenu : titres et points clés des sections + résumé de leçon (story #41), sans Markdown. */
    private Document takeawaysOf(String courseId) {
        Query query = Query.query(Criteria.where("_id").is(courseId));
        query.fields().include("sections.order", "sections.title", "sections.keyTakeaways", "lessonSummary");
        return mongo.findOne(query, Document.class, mongo.getCollectionName(CourseContent.class));
    }

    /** Sections (documents projetés) -> points clés, dans l'ordre des numéros (anglais). */
    static List<CourseTakeaways.SectionTakeaways> takeaways(List<Document> sections) {
        return takeaways("?", sections);
    }

    /**
     * Sections (documents projetés) -> points clés SERVIS (story #128 : langue du contenu ; anciens documents à
     * chaînes et nouveaux {@code {en, fr}} acceptés), dans l'ordre des numéros.
     */
    static List<CourseTakeaways.SectionTakeaways> takeaways(String courseId, List<Document> sections) {
        String key = "course:" + courseId + ".section:";
        return sections.stream()
                .map(s -> new CourseTakeaways.SectionTakeaways(s.getInteger("order", 0),
                        com.learnai.i18n.ContentLocale.text(key + s.getInteger("order", 0) + ".title",
                                com.learnai.i18n.LocalizedText.stored(s.get("title"))),
                        com.learnai.i18n.ContentLocale.texts(key + s.getInteger("order", 0) + ".keyTakeaways",
                                stored(s.get("keyTakeaways")))))
                .sorted(java.util.Comparator.comparingInt(CourseTakeaways.SectionTakeaways::order))
                .toList();
    }

    private static List<com.learnai.i18n.LocalizedText> stored(Object list) {
        return list instanceof List<?> values
                ? values.stream().map(com.learnai.i18n.LocalizedText::stored).filter(java.util.Objects::nonNull).toList()
                : List.of();
    }

    /**
     * Contrôle d'accès commun aux endpoints de cours et d'examen : localise le cours dans la roadmap de
     * l'apprenant et refuse l'accès s'il est verrouillé (story #54 : seul un cours déjà VALIDATED d'un module redevenu verrouillé reste accessible).
     *
     * @throws CourseNotFoundException cours inconnu de la roadmap
     * @throws CourseLockedException   cours verrouillé (modules prérequis non validés)
     */
    public static AccessibleCourse requireAccessible(RoadmapResponse roadmap, String courseId) {
        for (StepView step : roadmap.steps()) {
            for (CourseView course : step.courses()) {
                if (course.id().equals(courseId)) {
                    if (course.status() == Status.LOCKED) {
                        throw new CourseLockedException(step.missingPrerequisites());
                    }
                    return new AccessibleCourse(step, course);
                }
            }
        }
        throw new CourseNotFoundException();
    }

    static CourseResponse find(RoadmapResponse roadmap, String courseId,
                               Function<String, List<CourseSection>> sectionsOf) {
        AccessibleCourse access = requireAccessible(roadmap, courseId);
        StepView step = access.step();
        CourseView course = access.course();
        List<CourseSection> sections = sectionsOf.apply(course.id());
        return new CourseResponse(course.id(), step.id(), step.title(), course.order(), course.title(),
                course.summary(), course.durationMinutes(), course.status(), sections, course.duration());
    }

    /** Cours accessible et l'étape (module) qui le contient. */
    public record AccessibleCourse(StepView step, CourseView course) {
    }
}
