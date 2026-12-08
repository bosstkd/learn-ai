package com.learnai.recall;

import java.time.Instant;
import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Mini-quiz passé par l'apprenant (story #28, collection {@code section_recall_skips}, un document par choix, jamais
 * modifié) : {@code questionIds} = questions du quiz laissées sans réponse. Sert aux statistiques
 * ({@link SectionRecallService#stats}) ; n'a aucun effet sur la répétition espacée ni sur l'examen.
 */
@Document(collection = "section_recall_skips")
@CompoundIndex(name = "ix_section_recall_skips_user_course_section", def = "{'userId': 1, 'courseId': 1, 'section': 1}")
public record SectionRecallSkip(@Id String id, String userId, String courseId, int section, List<String> questionIds,
                                Instant skippedAt) {
}
