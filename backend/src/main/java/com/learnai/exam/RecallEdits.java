package com.learnai.exam;

import com.learnai.exam.ExamAdminRequests.AdminQuestion;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

/**
 * Story #121 : banques de RAPPEL modifiées ou créées en ligne dont la version n'est pas dans les fichiers livrés
 * ({@code recall/<courseId>.json}), exportées au format des fichiers ({@code GET /api/admin/recall/edits}) pour que
 * {@code course-review.py adopt-recall --edits recall-edits.json} les y REPORTE (au lieu d'une recopie à la main),
 * avant {@code record}. {@code base} = version du fichier dont la modification est partie (journal
 * {@link RecallBankRevision}) : le script refuse si le fichier a changé depuis (fusion à la main).
 */
public final class RecallEdits {

    /** Nom du fichier téléchargé (argument de {@code adopt-recall --edits}). */
    public static final String FILE_NAME = "recall-edits.json";
    /** Marqueur de format lu par le script. */
    public static final String FORMAT = "learnai-recall-edits/1";

    private RecallEdits() {
    }

    /**
     * Banque d'un cours à reporter : {@code edited} = questions servies (format des fichiers) ; {@code base} = version
     * du fichier livré dont elle est partie (null : créée en ligne sans fichier, ou version introuvable).
     */
    public record Edit(String courseId, String fingerprint, String fileFingerprint, Instant updatedAt,
                       List<AdminQuestion> base, List<AdminQuestion> edited) {
    }

    /** Export : {@code fileName}, {@code format}, une entrée par cours. */
    public record Export(String fileName, String format, List<Edit> edits) {
    }

    /**
     * Banques à reporter (pur) : modifiées en ligne, dont la version servie diffère du fichier livré actuel (ou, sans
     * fichier, non vide). {@code files} = questions livrées par cours ; {@code journal(courseId, empreinte)} =
     * questions de cette version au journal (null si absente).
     */
    public static List<Edit> of(List<RecallBankEntry> entries, Map<String, List<ExamDefinition.Question>> files,
                                BiFunction<String, String, List<AdminQuestion>> journal) {
        List<Edit> edits = new ArrayList<>();
        entries.stream().sorted(Comparator.comparing(RecallBankEntry::courseId)).forEach(entry -> {
            if (!entry.editedOnline()) {
                return;
            }
            List<ExamDefinition.Question> file = files.get(entry.courseId());
            boolean reported = file == null ? entry.questions().isEmpty()
                    : RecallQuestions.fingerprintOf(file).equals(entry.fingerprint());
            if (reported) {
                return;
            }
            List<AdminQuestion> base = entry.fileFingerprint() == null ? null
                    : journal.apply(entry.courseId(), entry.fileFingerprint());
            edits.add(new Edit(entry.courseId(), entry.fingerprint(), entry.fileFingerprint(), entry.updatedAt(), base,
                    entry.questions()));
        });
        return edits;
    }
}
