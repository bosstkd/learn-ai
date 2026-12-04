package com.learnai.exam;

import java.time.Instant;
import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Conflit de fusion EN ATTENTE D'ARBITRAGE (story #102, collection {@code exam_merge_conflicts}) : à l'import d'une
 * nouvelle version d'un fichier d'examen, des champs modifiés en base l'ont aussi été dans le fichier ;
 * {@link ExamBankSeeder} a écrit la version du fichier (la banque reste cohérente) et inscrit ici les champs perdus.
 * Un administrateur choisit ensuite, champ par champ, de garder le fichier ou de rétablir la version faite en base
 * ({@code POST /api/admin/exams/conflicts/...}, {@link ExamAdminService#resolve}).
 * {@code id} = clé de la question ({@code courseId:questionId}, un conflit par question, remplacé au conflit
 * suivant) ; {@code databaseRevisionId} = version de la base au journal ({@link ExamQuestionRevision}) ;
 * {@code mergedFingerprint} = empreinte de la question écrite par l'import : si la question a changé depuis, le
 * conflit n'est plus à jour (arbitrage refusé, 409 ; il peut être écarté).
 */
@Document(collection = "exam_merge_conflicts")
public record ExamMergeConflict(@Id String id, String courseId, String questionId, List<String> fields,
                                String databaseRevisionId, String mergedFingerprint, Instant detectedAt) {

    public ExamMergeConflict {
        fields = fields == null ? List.of() : List.copyOf(fields);
    }

    /** Conflit entre la version {@code database} (perdue) et la question {@code written} par l'import. */
    public static ExamMergeConflict of(ExamQuestion database, ExamQuestion written, List<String> fields, Instant at) {
        return new ExamMergeConflict(written.id(), written.courseId(), written.questionId(), fields,
                ExamQuestionRevision.idOf(database.id(), database.fingerprint()), written.fingerprint(), at);
    }
}
