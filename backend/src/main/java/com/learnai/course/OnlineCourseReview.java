package com.learnai.course;

import java.time.Instant;
import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Story #114 : relecture HUMAINE d'un cours dont le contenu est géré EN LIGNE (absent du registre livré
 * {@code course-reviews.json}, qui ne connaît que les fichiers). Ne vaut que pour la version relue
 * ({@code contentSha256} = {@code FileVersions.markdown} du Markdown source) ; supprimée quand l'examen du cours
 * change ({@link OnlineCourseReviews#invalidate}).
 *
 * @param id       identifiant du cours
 * @param checked  points de la liste de relecture cochés ({@link OnlineCourseReviews#CHECKLIST}, tous exigés)
 * @param reviewer email de l'administrateur qui a relu
 */
@Document(collection = "online_course_reviews")
public record OnlineCourseReview(@Id String id, String contentSha256, String reviewer, Instant reviewedAt,
                                 List<String> checked) {
}
