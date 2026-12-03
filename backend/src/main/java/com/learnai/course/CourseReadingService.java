package com.learnai.course;

import com.learnai.roadmap.RoadmapService;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

/**
 * Suivi de lecture des sections d'un cours (story #22) : une section affichée est marquée lue
 * ({@link #markRead}), et l'examen exige que toutes les sections soient lues ({@link #requireAllRead}).
 * Écriture = 1 upsert atomique ({@code $addToSet}) d'un seul document par apprenant et cours : idempotente.
 */
@Service
public class CourseReadingService {

    private final RoadmapService roadmapService;
    private final CourseContentRepository contents;
    private final CourseReadingRepository readings;
    private final MongoTemplate mongo;
    private final Clock clock;

    public CourseReadingService(RoadmapService roadmapService, CourseContentRepository contents,
                                CourseReadingRepository readings, MongoTemplate mongo, Clock clock) {
        this.roadmapService = roadmapService;
        this.contents = contents;
        this.readings = readings;
        this.mongo = mongo;
        this.clock = clock;
    }

    /**
     * Marque la section {@code order} comme lue (contrôle d'accès du cours d'abord : 404/403).
     *
     * @throws SectionNotFoundException le cours n'a pas cette section
     */
    public CourseReadingProgress markRead(String userId, String courseId, int order) {
        CourseService.requireAccessible(roadmapService.roadmapForCourse(userId, courseId), courseId);
        return markReadOfAccessibleCourse(userId, courseId, order);
    }

    /**
     * Comme {@link #markRead}, pour un appelant qui a déjà vérifié l'accès au cours (pas de relecture de la
     * roadmap : 1 lecture du contenu + 1 écriture).
     *
     * @throws SectionNotFoundException le cours n'a pas cette section
     */
    public CourseReadingProgress markReadOfAccessibleCourse(String userId, String courseId, int order) {
        List<CourseSection> sections = sectionsOf(courseId);
        if (sections.stream().noneMatch(s -> s.order() == order)) {
            throw new SectionNotFoundException();
        }
        CourseReading saved;
        try {
            saved = addRead(userId, courseId, order);
        } catch (DuplicateKeyException e) {
            saved = addRead(userId, courseId, order); // upsert concurrent : le document existe désormais
        }
        return progress(courseId, sections, saved.readSections());
    }

    private CourseReading addRead(String userId, String courseId, int order) {
        return mongo.findAndModify(
                Query.query(Criteria.where("_id").is(CourseReading.key(userId, courseId))),
                new Update().addToSet("readSections", order).set("userId", userId).set("courseId", courseId)
                        .set("updatedAt", clock.instant()),
                FindAndModifyOptions.options().upsert(true).returnNew(true), CourseReading.class);
    }

    /** Numéros des sections lues par l'apprenant (croissants ; vide si aucune). */
    public List<Integer> readSections(String userId, String courseId) {
        return readings.findById(CourseReading.key(userId, courseId))
                .map(r -> sorted(r.readSections())).orElse(List.of());
    }

    /**
     * Refuse l'examen tant qu'une section du cours n'a pas été lue (1 lecture du contenu + 1 de la lecture).
     *
     * @throws CourseNotReadException sections non lues, dans l'ordre du cours
     */
    public void requireAllRead(String userId, String courseId) {
        List<CourseNotReadException.UnreadSection> unread = unread(sectionsOf(courseId),
                readSections(userId, courseId));
        if (!unread.isEmpty()) {
            throw new CourseNotReadException(unread);
        }
    }

    /**
     * Numéro -> titre des sections du cours, dans l'ordre (vide si le cours n'a pas de contenu) : liens de révision
     * de la correction d'un examen (story #39 ; 1 lecture du contenu).
     */
    public Map<Integer, String> sectionTitles(String courseId) {
        Map<Integer, String> titles = new LinkedHashMap<>();
        sectionsOf(courseId).forEach(s -> titles.put(s.order(), s.title()));
        return titles;
    }

    /** Sections non lues (fonction pure), dans l'ordre du cours. */
    static List<CourseNotReadException.UnreadSection> unread(List<CourseSection> sections, Collection<Integer> read) {
        Set<Integer> done = Set.copyOf(read);
        List<CourseNotReadException.UnreadSection> unread = new ArrayList<>();
        for (CourseSection s : sections) {
            if (!done.contains(s.order())) {
                unread.add(new CourseNotReadException.UnreadSection(s.order(), s.title()));
            }
        }
        return unread;
    }

    static CourseReadingProgress progress(String courseId, List<CourseSection> sections, Collection<Integer> read) {
        return new CourseReadingProgress(courseId, sorted(read), sections.size(), unread(sections, read).isEmpty());
    }

    private List<CourseSection> sectionsOf(String courseId) {
        return contents.findById(courseId).map(CourseContent::getSections).orElse(List.of());
    }

    private static List<Integer> sorted(Collection<Integer> values) {
        return values == null ? List.of() : List.copyOf(new TreeSet<>(values));
    }
}
