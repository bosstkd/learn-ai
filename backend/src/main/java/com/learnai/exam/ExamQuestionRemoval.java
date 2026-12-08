package com.learnai.exam;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Story #114 : question LIVRÉE (venue d'un fichier d'examen) retirée en ligne par un administrateur
 * ({@link ExamBankAdmin}). Sans cette trace, l'import ({@link ExamBankSeeder}) la réinsérait au redémarrage suivant :
 * elle reste retirée tant qu'un administrateur ne la remet pas (en ligne, ou en rendant le cours à ses fichiers).
 * {@code sourceSha256} = empreinte de la version du fichier retirée : une nouvelle version du fichier est signalée
 * (avertissement) sans être réinsérée. Supprimée quand la question est remise en ligne ou disparaît du fichier.
 *
 * @param id identifiant de la question ({@link ExamQuestion#idOf})
 */
@Document(collection = "exam_question_removals")
public record ExamQuestionRemoval(@Id String id, String courseId, String questionId, String sourceSha256,
                                  Instant removedAt) {

    static ExamQuestionRemoval of(ExamQuestion removed, Instant at) {
        return new ExamQuestionRemoval(removed.id(), removed.courseId(), removed.questionId(), removed.sourceSha256(),
                at);
    }
}
