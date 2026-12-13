package com.learnai.course;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

/**
 * Suivi de lecture des sections d'un cours (story #22) : une section affichée est marquée lue
 * ({@link #markReadOfAccessibleCourse}, appelé par {@code PUT /api/progress/{courseId}} après le contrôle d'accès),
 * et l'examen exige que toutes les sections soient lues ({@link #requireAllRead}). Écriture = 1 upsert atomique
 * ({@code $addToSet}) d'un seul document par apprenant et cours : idempotente. {@code course_section_reads} est
 * la SEULE liste des sections lues (story #94 : plus de copie dans {@code course_progress}, plus de route
 * {@code POST /api/courses/{id}/sections/{n}/read}).
 */
@Service
public class CourseReadingService {

    private final CourseContentRepository contents;
    private final CourseReadingRepository readings;
    private final MongoTemplate mongo;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    public CourseReadingService(CourseContentRepository contents,
                                CourseReadingRepository readings, MongoTemplate mongo, Clock clock,
                                ApplicationEventPublisher events) {
        this.contents = contents;
        this.readings = readings;
        this.mongo = mongo;
        this.clock = clock;
        this.events = events;
    }

    /**
     * Marque la section {@code order} comme lue, pour un appelant qui a déjà vérifié l'accès au cours (pas de
     * lecture de la roadmap : 1 lecture du contenu + 1 écriture). {@code readSections} de la réponse = sections
     * lues qui existent encore dans le cours. Publie {@link SectionDisplayed} (story #125).
     *
     * @throws SectionNotFoundException le cours n'a pas cette section
     */
    public CourseReadingProgress markReadOfAccessibleCourse(String userId, String courseId, int order) {
        return markReadOfAccessibleCourse(userId, courseId, order, null);
    }

    /** Comme {@link #markReadOfAccessibleCourse(String, String, int)}, depuis l'onglet {@code viewId} (story #126). */
    public CourseReadingProgress markReadOfAccessibleCourse(String userId, String courseId, int order, String viewId) {
        return markReadOfAccessibleCourse(userId, courseId, order, viewId, false);
    }

    /**
     * Comme ci-dessus ; story #156 : {@code reachedEnd} = la fin de la section a été vue à l'écran => section
     * TERMINÉE ({@code completedSections}, {@code $addToSet} atomique) ; la PREMIÈRE fois, sa date est ajoutée à
     * {@code completionDates} (2e écriture, seulement ce jour-là) et {@code newlyCompleted} est vrai.
     */
    public CourseReadingProgress markReadOfAccessibleCourse(String userId, String courseId, int order, String viewId,
                                                            boolean reachedEnd) {
        return markReadOfAccessibleCourse(userId, courseId, order, viewId, reachedEnd, section -> 0);
    }

    /**
     * Comme ci-dessus ; story #161 : {@code missingReadingSeconds} donne, pour la section, les secondes de lecture
     * active qui manquent encore (0 = assez lue) ; appelé seulement si {@code reachedEnd}. Fin vue trop tôt (défilement
     * rapide jusqu'en bas) => la section n'est PAS terminée et {@link CourseReadingProgress#completionWaitSeconds()}
     * indique le temps manquant (le navigateur renverra la fin vue plus tard).
     */
    public CourseReadingProgress markReadOfAccessibleCourse(String userId, String courseId, int order, String viewId,
                                                            boolean reachedEnd,
                                                            java.util.function.ToIntFunction<CourseSection> missingReadingSeconds) {
        List<CourseSection> sections = sectionsOf(courseId);
        CourseSection section = sections.stream().filter(s -> s.order() == order).findFirst()
                .orElseThrow(SectionNotFoundException::new);
        int wait = reachedEnd ? Math.max(0, missingReadingSeconds.applyAsInt(section)) : 0;
        boolean asked = reachedEnd;
        reachedEnd = reachedEnd && wait == 0;
        CourseReading before;
        try {
            before = addRead(userId, courseId, order, reachedEnd);
        } catch (DuplicateKeyException e) {
            before = addRead(userId, courseId, order, reachedEnd); // upsert concurrent : le document existe désormais
        }
        boolean newlyCompleted = reachedEnd && (before == null || before.completedSections() == null
                || !before.completedSections().contains(order));
        if (newlyCompleted) { // un seul appel concurrent voit la section absente ($addToSet atomique)
            mongo.updateFirst(Query.query(Criteria.where("_id").is(CourseReading.key(userId, courseId))),
                    new Update().push("completionDates", java.util.Date.from(clock.instant())), CourseReading.class);
        }
        // Story #62 : document AVANT l'écriture => la section était-elle déjà lue ? (un seul appel concurrent la
        // voit absente : $addToSet atomique)
        List<Integer> previous = before == null || before.readSections() == null ? List.of() : before.readSections();
        boolean newlyRead = !previous.contains(order);
        List<Integer> read = new ArrayList<>(previous);
        if (newlyRead) {
            read.add(order);
        }
        // Story #125 : section affichée (dans n'importe quel onglet) => un rappel « livre fermé » en cours sur
        // cette section ne l'est plus.
        events.publishEvent(new SectionDisplayed(userId, courseId, order, clock.instant(), viewId));
        boolean completed = newlyCompleted || (before != null && before.completedSections() != null
                && before.completedSections().contains(order));
        return progress(courseId, sections, read).withNewlyRead(newlyRead).withNewlyCompleted(newlyCompleted)
                .withCompletion(completed, asked && !completed ? wait : 0);
    }

    private CourseReading addRead(String userId, String courseId, int order, boolean reachedEnd) {
        Update update = new Update().addToSet("readSections", order).set("userId", userId).set("courseId", courseId)
                .set("updatedAt", clock.instant());
        if (reachedEnd) {
            update.addToSet("completedSections", order);
        }
        return mongo.findAndModify(
                Query.query(Criteria.where("_id").is(CourseReading.key(userId, courseId))),
                update,
                FindAndModifyOptions.options().upsert(true).returnNew(false), CourseReading.class);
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

    /**
     * Story #128 : titres des sections par langue (1 lecture) : {@link SectionTitles#english()} pour les contrôles
     * (relectures, empreintes), {@link SectionTitles#served()} pour l'affichage (langue du contenu, repli noté).
     */
    public SectionTitles localizedSectionTitles(String courseId) {
        return new SectionTitles(courseId, sectionsOf(courseId));
    }

    /** Titres de sections d'un cours, en anglais ou servis. */
    public record SectionTitles(String courseId, List<CourseSection> sections) {

        public Map<Integer, String> english() {
            Map<Integer, String> titles = new LinkedHashMap<>();
            sections.forEach(s -> titles.put(s.order(), s.title()));
            return titles;
        }

        public Map<Integer, String> served() {
            Map<Integer, String> titles = new LinkedHashMap<>();
            sections.forEach(s -> titles.put(s.order(), s.servedTitle(courseId)));
            return titles;
        }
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
        Set<Integer> existing = new java.util.HashSet<>();
        sections.forEach(s -> existing.add(s.order()));
        List<Integer> current = read == null ? List.of() : read.stream().filter(existing::contains).toList();
        return new CourseReadingProgress(courseId, sorted(current), sections.size(), unread(sections, current).isEmpty());
    }

    private List<CourseSection> sectionsOf(String courseId) {
        return contents.findById(courseId).map(CourseContent::getSections).orElse(List.of());
    }

    private static List<Integer> sorted(Collection<Integer> values) {
        return values == null ? List.of() : List.copyOf(new TreeSet<>(values));
    }
}
