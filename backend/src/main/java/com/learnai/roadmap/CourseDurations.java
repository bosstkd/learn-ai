package com.learnai.roadmap;

import java.util.Collection;
import java.util.Map;

/**
 * Source d'une partie de la durée estimée des cours (jamais saisie dans le fichier de roadmap) :
 * {@code course.ContentCourseDurations} (lecture + pratique, calculées à partir du contenu) et
 * {@code exam.ExamCourseDurations} (examen, à partir du nombre de questions). {@link RoadmapCatalog} additionne
 * toutes les sources déclarées.
 */
public interface CourseDurations {

    /** Part de la durée des cours demandés connue de cette source ; un cours absent de la réponse = 0. */
    Map<String, CourseDuration> durationsByCourse(Collection<String> courseIds);
}
