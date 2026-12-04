package com.learnai.exam;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Journal des versions d'une question d'examen (story #101, collection {@code exam_question_revisions}) : TRACE des
 * modifications faites directement en base et BASE commune de la fusion à trois voies de {@link ExamBankSeeder}.
 * {@code _id} = {@link #idOf} ({@code courseId:questionId|empreinte}) : une version n'est inscrite qu'une fois ;
 * {@code content} = la question telle qu'elle était ; {@code origin} : {@link Origin#FILE} = version importée d'un
 * fichier relu, {@link Origin#DATABASE} = version modifiée (ou saisie) en base, constatée au démarrage ;
 * {@code recordedAt} = première constatation. Jamais modifié ni supprimé par l'application.
 */
@Document(collection = "exam_question_revisions")
@CompoundIndex(name = "ix_exam_question_revisions_question", def = "{'questionKey': 1, 'recordedAt': 1}")
public record ExamQuestionRevision(@Id String id, String questionKey, String courseId, String fingerprint,
                                   Origin origin, ExamQuestion content, Instant recordedAt) {

    /** Provenance d'une version. */
    public enum Origin { FILE, DATABASE }

    public static String idOf(String questionKey, String fingerprint) {
        return questionKey + "|" + fingerprint;
    }

    /** Version {@code origin} de la question {@code q} (son contenu, empreinte comprise), constatée à {@code at}. */
    public static ExamQuestionRevision of(ExamQuestion q, Origin origin, Instant at) {
        String fingerprint = q.fingerprint();
        return new ExamQuestionRevision(idOf(q.id(), fingerprint), q.id(), q.courseId(), fingerprint, origin, q, at);
    }
}
