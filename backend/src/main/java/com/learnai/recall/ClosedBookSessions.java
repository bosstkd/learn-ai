package com.learnai.recall;

import com.learnai.course.CourseContentServed;
import com.learnai.course.SectionDisplayed;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.context.event.EventListener;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * Story #125/#126 : contrôle SERVEUR du rappel « livre fermé ». {@link #start} enregistre le démarrage ; ensuite le
 * rappel devient « exposé » si :
 * <ul>
 *   <li>la section est affichée ({@link SectionDisplayed}, {@code PUT /api/progress/{courseId}}, tout onglet) ;</li>
 *   <li>le contenu du cours est envoyé ({@link CourseContentServed} : {@code GET /api/courses/{id}} ou
 *       {@code /takeaways}, même par un appel direct à l'API) ;</li>
 *   <li>au démarrage, la section est déjà ouverte dans un AUTRE onglet ({@link SectionView}, onglets identifiés par
 *       l'en-tête {@code X-View-Id}) ou l'onglet qui démarre ne s'identifie pas.</li>
 * </ul>
 * {@link #closedBook} dit si une réponse a été donnée section masquée. Une réponse « livre ouvert » reste corrigée et
 * enregistrée, mais une réponse JUSTE ne fait pas avancer la répétition espacée.
 */
@Component
public class ClosedBookSessions {

    /** Au-delà, un rappel démarré n'est plus « en cours » (onglet oublié) ; même durée pour un onglet affiché. */
    public static final Duration MAX_AGE = Duration.ofHours(1);

    private final MongoTemplate mongo;
    private final Clock clock;

    public ClosedBookSessions(MongoTemplate mongo, Clock clock) {
        this.mongo = mongo;
        this.clock = clock;
    }

    /** Démarrage sans onglet identifié : jamais « livre fermé » (story #126). */
    public ClosedBookSession start(String userId, String courseId, int section) {
        return start(userId, courseId, section, null).session();
    }

    /**
     * Démarre le rappel depuis l'onglet {@code viewId}. Déjà exposé (exposedAt = démarrage) si l'onglet est inconnu
     * ou si un autre onglet affiche cette section depuis moins de {@link #MAX_AGE}.
     */
    public Started start(String userId, String courseId, int section, String viewId) {
        Instant now = clock.instant();
        boolean openElsewhere = viewId != null && openElsewhere(userId, courseId, section, viewId, now);
        boolean exposed = viewId == null || openElsewhere;
        ClosedBookSession saved = mongo.save(new ClosedBookSession(ClosedBookSession.key(userId, courseId, section),
                userId, courseId, section, now, exposed ? now : null, now.plus(MAX_AGE).plus(MAX_AGE)));
        return new Started(saved, !exposed, openElsewhere);
    }

    /** Démarrage : session enregistrée, « livre fermé » possible, section ouverte ailleurs. */
    public record Started(ClosedBookSession session, boolean closedBook, boolean openElsewhere) {
    }

    private boolean openElsewhere(String userId, String courseId, int section, String viewId, Instant now) {
        return mongo.exists(Query.query(Criteria.where("userId").is(userId).and("courseId").is(courseId)
                .and("section").is(section).and("viewId").ne(viewId)
                .and("displayedAt").gte(now.minus(MAX_AGE))), SectionView.class);
    }

    public boolean closedBook(String userId, String courseId, int section) {
        ClosedBookSession session = mongo.findById(ClosedBookSession.key(userId, courseId, section),
                ClosedBookSession.class);
        return ClosedBookSession.closedBookAt(session, clock.instant(), MAX_AGE);
    }

    /**
     * Section affichée : le rappel en cours sur cette section (démarré avant) devient « exposé » (1 écriture) et la
     * section affichée par l'onglet est notée (1 écriture, story #126).
     */
    @EventListener
    public void onSectionDisplayed(SectionDisplayed event) {
        mongo.updateFirst(Query.query(Criteria.where("_id")
                        .is(ClosedBookSession.key(event.userId(), event.courseId(), event.section()))
                        .and("exposedAt").is(null).and("startedAt").lte(event.at())),
                new Update().set("exposedAt", event.at()), ClosedBookSession.class);
        String view = event.viewId() == null ? SectionView.UNKNOWN_VIEW : event.viewId();
        mongo.save(new SectionView(SectionView.key(event.userId(), event.courseId(), event.viewId()),
                event.userId(), event.courseId(), view, event.section(), event.at(), event.at().plus(MAX_AGE)));
    }

    /** Story #126 : contenu du cours envoyé => tous les rappels en cours de ce cours démarrés avant sont exposés. */
    @EventListener
    public void onCourseContentServed(CourseContentServed event) {
        mongo.updateMulti(Query.query(Criteria.where("userId").is(event.userId()).and("courseId").is(event.courseId())
                        .and("exposedAt").is(null).and("startedAt").lte(event.at())),
                new Update().set("exposedAt", event.at()), ClosedBookSession.class);
    }

    /** Story #126 : l'onglet quitte le cours (fermé, autre page) : il n'affiche plus de section. */
    public void leave(String userId, String courseId, String viewId) {
        mongo.remove(Query.query(Criteria.where("_id").is(SectionView.key(userId, courseId, viewId))),
                SectionView.class);
    }
}
