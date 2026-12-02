package com.learnai.roadmap;

import java.util.Collection;
import java.util.Map;

/**
 * Source unique de la durée estimée d'un cours : elle est calculée à partir de son contenu (temps de lecture
 * des sections, voir {@code course.CourseMarkdown}), jamais saisie dans le fichier de roadmap.
 */
public interface CourseDurations {

    /** Durée (minutes) des cours demandés qui ont un contenu ; un cours absent de la réponse n'en a pas (0). */
    Map<String, Integer> minutesByCourse(Collection<String> courseIds);
}
