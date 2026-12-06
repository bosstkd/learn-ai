package com.learnai.exam;

import com.learnai.exam.ExamAdminRequests.AdminQuestion;
import java.time.Instant;
import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Story #111 : banque de RAPPEL d'un cours EN BASE (collection {@code recall_banks}, {@code _id} = courseId), servie
 * aux apprenants ({@link RecallBank}). {@code questions} au format des fichiers ; {@code fingerprint} = empreinte de
 * ces questions ({@link RecallQuestions#fingerprint}) ; {@code fileFingerprint} = empreinte de la version du fichier
 * livré dont elle provient (null : créée en ligne sans fichier) ; {@code editedOnline} : modifiée par un
 * administrateur, LA BASE FAIT FOI (l'import ne la remplace plus) ; {@code pendingFileFingerprint} = version plus
 * récente du fichier livrée depuis (non appliquée, reprise possible depuis l'écran d'administration).
 */
@Document(collection = "recall_banks")
public record RecallBankEntry(@Id String courseId, List<AdminQuestion> questions, String fingerprint,
                              String fileFingerprint, String pendingFileFingerprint, boolean editedOnline,
                              Instant updatedAt, String updatedBy) {

    public RecallBankEntry {
        questions = questions == null ? List.of() : List.copyOf(questions);
    }

    /** Version importée telle quelle du fichier livré. */
    public static RecallBankEntry fromFile(String courseId, List<ExamDefinition.Question> questions, Instant now) {
        List<AdminQuestion> stored = RecallQuestions.stored(questions);
        String fingerprint = RecallQuestions.fingerprint(stored);
        return new RecallBankEntry(courseId, stored, fingerprint, fingerprint, null, false, now, null);
    }

    /** Version enregistrée en ligne par {@code by}, gardant la version de fichier de référence. */
    public RecallBankEntry editedOnline(List<ExamDefinition.Question> edited, Instant now, String by) {
        List<AdminQuestion> stored = RecallQuestions.stored(edited);
        return new RecallBankEntry(courseId, stored, RecallQuestions.fingerprint(stored), fileFingerprint,
                pendingFileFingerprint, true, now, by);
    }

    /** Même banque, version plus récente du fichier notée en attente. */
    public RecallBankEntry withPendingFile(String pending) {
        return new RecallBankEntry(courseId, questions, fingerprint, fileFingerprint, pending, editedOnline, updatedAt,
                updatedBy);
    }

    /** Une version du fichier plus récente que celle de référence attend-elle d'être reprise ? */
    public boolean fileUpdatePending() {
        return pendingFileFingerprint != null;
    }
}
