package com.learnai.exam;

import com.learnai.exam.ExamAdminRequests.AdminQuestion;
import java.time.Instant;
import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Story #111 : JOURNAL des versions de la banque de rappel d'un cours (collection {@code recall_bank_revisions},
 * jamais effacé) : chaque version importée d'un fichier ({@link Origin#FILE}) ou enregistrée en ligne
 * ({@link Origin#DATABASE}) est inscrite AVANT l'écriture qui la remplace ou l'installe. {@code _id} =
 * {@code courseId|empreinte} : inscription idempotente.
 */
@Document(collection = "recall_bank_revisions")
public record RecallBankRevision(@Id String id, String courseId, String fingerprint, Origin origin,
                                 List<AdminQuestion> questions, Instant recordedAt, String recordedBy) {

    /** Provenance de la version. */
    public enum Origin { FILE, DATABASE }

    public static String idOf(String courseId, String fingerprint) {
        return courseId + "|" + fingerprint;
    }

    /** Version {@code entry} inscrite maintenant. */
    public static RecallBankRevision of(RecallBankEntry entry, Instant now, String by) {
        return new RecallBankRevision(idOf(entry.courseId(), entry.fingerprint()), entry.courseId(),
                entry.fingerprint(), entry.editedOnline() ? Origin.DATABASE : Origin.FILE, entry.questions(), now, by);
    }
}
