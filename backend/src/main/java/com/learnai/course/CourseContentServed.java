package com.learnai.course;

import java.time.Instant;

/**
 * Story #126 : le contenu du cours (Markdown de TOUTES les sections, ou leurs points clés) vient d'être envoyé à
 * l'apprenant par {@code GET /api/courses/{id}} ou {@code GET /api/courses/{id}/takeaways}, que ce soit par
 * l'interface ou par un appel direct à l'API. Écouté par le rappel « livre fermé » : un rappel démarré avant n'est
 * plus « livre fermé ».
 */
public record CourseContentServed(String userId, String courseId, Instant at) {
}
