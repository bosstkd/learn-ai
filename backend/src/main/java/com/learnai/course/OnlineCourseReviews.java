package com.learnai.course;

import com.learnai.roadmap.FileVersions;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

/**
 * Story #114 : relecture des cours dont le contenu est géré en ligne ({@link CourseContent#isEditedOnline()}), qui
 * échappent au registre livré ({@link CourseReviews}). Un administrateur relit la version actuelle avec la même liste
 * de six points que {@code scripts/course-review.py} (anglais britannique vérifié par LanguageTool avec
 * {@code scripts/online-content-check.py} sur l'export du cours) ; tant que ce n'est pas fait, le cours est
 * « non relu » pour les apprenants. {@code CONTENT_REQUIRE_HUMAN_REVIEW=true} : publication refusée sans relecture à
 * jour (règles appliquées par l'administration du contenu).
 */
@Component
public class OnlineCourseReviews {

    /** Les six points relus (mêmes noms que {@code CHECKLIST} de {@code scripts/course-review.py}). */
    public static final List<String> CHECKLIST = List.of("english", "technical-accuracy", "fit-with-summary",
            "anchoring", "exam", "originality");

    private final MongoTemplate mongo;
    private final Clock clock;
    private final boolean required;

    public OnlineCourseReviews(MongoTemplate mongo, Clock clock,
                               @Value("${app.content.require-human-review:false}") boolean required) {
        this.mongo = mongo;
        this.clock = clock;
        this.required = required;
    }

    /** {@code CONTENT_REQUIRE_HUMAN_REVIEW} : relecture humaine exigée avant publication. */
    public boolean required() {
        return required;
    }

    /** Empreinte de la version relue d'un contenu (Markdown source). */
    public static String fingerprint(CourseContent content) {
        return FileVersions.markdown(content.source());
    }

    /** Relecture À JOUR du contenu (même empreinte), sinon vide. */
    public Optional<OnlineCourseReview> current(CourseContent content) {
        if (content == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(mongo.findById(content.getId(), OnlineCourseReview.class))
                .filter(r -> r.contentSha256().equals(fingerprint(content)));
    }

    /** Relecture exposée à l'apprenant : HUMAN si à jour, sinon {@link CourseReviews.Review#NONE}. */
    public CourseReviews.Review of(CourseContent content) {
        return current(content).map(r -> new CourseReviews.Review(CourseReviews.Kind.HUMAN,
                LocalDate.ofInstant(r.reviewedAt(), ZoneOffset.UTC))).orElse(CourseReviews.Review.NONE);
    }

    /** Enregistre la relecture de la version actuelle (remplace la précédente). */
    public OnlineCourseReview record(CourseContent content, String reviewer, List<String> checked) {
        OnlineCourseReview review = new OnlineCourseReview(content.getId(), fingerprint(content), reviewer,
                clock.instant(), List.copyOf(checked));
        mongo.save(review);
        return review;
    }

    /** Oublie les relectures des cours donnés (examen modifié, cours rendu à ses fichiers ou supprimé). */
    public long invalidate(Collection<String> courseIds) {
        if (courseIds.isEmpty()) {
            return 0;
        }
        return mongo.remove(Query.query(Criteria.where("_id").in(courseIds)), OnlineCourseReview.class)
                .getDeletedCount();
    }
}
