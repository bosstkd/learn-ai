package com.learnai.recall;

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
 * Story #125 : contrôle SERVEUR du rappel « livre fermé ». {@link #start} enregistre le démarrage ; toute section
 * affichée ensuite ({@link SectionDisplayed}, publié par {@code PUT /api/progress/{courseId}}, y compris depuis un
 * autre onglet) marque le rappel « exposé » ; {@link #closedBook} dit si une réponse a été donnée section masquée.
 * Une réponse « livre ouvert » reste corrigée et enregistrée, mais une réponse JUSTE ne fait pas avancer la
 * répétition espacée.
 */
@Component
public class ClosedBookSessions {

    /** Au-delà, un rappel démarré n'est plus « en cours » (onglet oublié). */
    public static final Duration MAX_AGE = Duration.ofHours(1);

    private final MongoTemplate mongo;
    private final Clock clock;

    public ClosedBookSessions(MongoTemplate mongo, Clock clock) {
        this.mongo = mongo;
        this.clock = clock;
    }

    public ClosedBookSession start(String userId, String courseId, int section) {
        Instant now = clock.instant();
        return mongo.save(new ClosedBookSession(ClosedBookSession.key(userId, courseId, section), userId, courseId,
                section, now, null, now.plus(MAX_AGE).plus(MAX_AGE)));
    }

    public boolean closedBook(String userId, String courseId, int section) {
        ClosedBookSession session = mongo.findById(ClosedBookSession.key(userId, courseId, section),
                ClosedBookSession.class);
        return ClosedBookSession.closedBookAt(session, clock.instant(), MAX_AGE);
    }

    /** Section affichée : le rappel en cours sur cette section (démarré avant) devient « exposé » (1 écriture). */
    @EventListener
    public void onSectionDisplayed(SectionDisplayed event) {
        mongo.updateFirst(Query.query(Criteria.where("_id")
                        .is(ClosedBookSession.key(event.userId(), event.courseId(), event.section()))
                        .and("exposedAt").is(null).and("startedAt").lte(event.at())),
                new Update().set("exposedAt", event.at()), ClosedBookSession.class);
    }
}
