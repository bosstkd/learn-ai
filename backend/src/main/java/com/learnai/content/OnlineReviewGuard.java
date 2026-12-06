package com.learnai.content;

import com.learnai.course.CourseContent;
import com.learnai.course.CourseContentRepository;
import com.learnai.course.OnlineCourseReviews;
import com.learnai.exam.ExamBankChanged;
import com.learnai.roadmap.Course;
import com.learnai.roadmap.CourseRepository;
import com.learnai.roadmap.RoadmapCatalog;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Story #114 : la relecture d'un cours géré en ligne ({@link OnlineCourseReviews}) ne vaut que pour la version relue.
 * <ul>
 *   <li>L'examen d'un cours change ({@link ExamBankChanged} : administration, import, journal) : sa relecture en
 *   ligne est oubliée ; avec {@code CONTENT_REQUIRE_HUMAN_REVIEW=true}, le cours publié est DÉPUBLIÉ (avertissement)
 *   jusqu'à une nouvelle relecture.</li>
 *   <li>Démarrage avec {@code CONTENT_REQUIRE_HUMAN_REVIEW=true} : refusé si un cours PUBLIÉ dont le contenu est géré
 *   en ligne n'a pas de relecture humaine à jour (même règle que pour les cours livrés, {@code CourseReviews}).</li>
 * </ul>
 */
@Component
@Order(9)
public class OnlineReviewGuard implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(OnlineReviewGuard.class);

    private final OnlineCourseReviews reviews;
    private final CourseContentRepository contents;
    private final CourseRepository courses;
    private final RoadmapCatalog catalog;

    public OnlineReviewGuard(OnlineCourseReviews reviews, CourseContentRepository contents, CourseRepository courses,
                             RoadmapCatalog catalog) {
        this.reviews = reviews;
        this.contents = contents;
        this.courses = courses;
        this.catalog = catalog;
    }

    @Override
    public void run(ApplicationArguments args) {
        List<String> unreviewed = publishedWithoutReview();
        if (unreviewed.isEmpty()) {
            return;
        }
        if (reviews.required()) {
            throw new IllegalStateException("CONTENT_REQUIRE_HUMAN_REVIEW=true but " + unreviewed.size()
                    + " published course(s) edited online have no human review of their current version: "
                    + String.join(", ", unreviewed) + ". Review them in the content administration (or unpublish "
                    + "them) with CONTENT_REQUIRE_HUMAN_REVIEW=false first.");
        }
        log.warn("{} published course(s) edited online await a human review (shown to learners as not reviewed): {}",
                unreviewed.size(), unreviewed);
    }

    /** Cours publiés dont le contenu est géré en ligne sans relecture humaine à jour (triés). */
    public List<String> publishedWithoutReview() {
        List<String> result = new ArrayList<>();
        for (CourseContentRepository.IdOnly online : contents.findByEditedOnlineTrue()) {
            Course course = courses.findById(online.getId()).orElse(null);
            if (course == null || !course.isPublished()) {
                continue;
            }
            CourseContent content = contents.findById(online.getId()).orElse(null);
            if (reviews.current(content).isEmpty()) {
                result.add(online.getId());
            }
        }
        result.sort(String::compareTo);
        return result;
    }

    @EventListener
    public void onExamBankChanged(ExamBankChanged event) {
        if (reviews.invalidate(event.courseIds()) == 0 || !reviews.required()) {
            return;
        }
        for (String courseId : event.courseIds()) {
            courses.findById(courseId).filter(Course::isPublished)
                    .filter(c -> contents.findById(courseId).map(CourseContent::isEditedOnline).orElse(false))
                    .ifPresent(c -> {
                        courses.save(Course.online(c.getId(), c.getRoadmapId(), c.getStepId(), c.getOrder(),
                                c.getTitle(), c.getSummary(), false, c.isCreatedOnline()).keepingFileVersions(c));
                        catalog.evict();
                        log.warn("Course '{}' unpublished: its exam changed after its human review "
                                + "(CONTENT_REQUIRE_HUMAN_REVIEW=true). Review it again, then publish it.", courseId);
                    });
        }
    }
}
