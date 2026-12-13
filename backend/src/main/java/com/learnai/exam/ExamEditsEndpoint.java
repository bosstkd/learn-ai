package com.learnai.exam;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.actuate.endpoint.annotation.ReadOperation;
import org.springframework.stereotype.Component;

/**
 * Interface d'exploitation des modifications faites EN BASE dans la banque d'examen (story #101) :
 * {@code GET /actuator/examedits} (boucle locale seulement, comme les métriques : {@code docker compose exec backend …})
 * liste chaque question modifiée en base depuis son import ({@code edited}) ou saisie en base sans fichier
 * ({@code database-only}), AU FORMAT DES FICHIERS D'EXAMEN : version de base importée du fichier ({@code base}, du
 * journal {@link ExamQuestionRevision} ; {@code null} si inconnue), version en base ({@code edited}), champs modifiés
 * et date de première constatation ({@code firstSeenAt}, {@code null} = modifiée depuis le dernier démarrage). Ce
 * document est l'entrée de {@code scripts/course-review.py adopt}, qui reporte les corrections dans les fichiers
 * relus (puis {@code record} les trace dans le registre de relecture). Lecture seule.
 */
@Component
@Endpoint(id = "examedits")
public class ExamEditsEndpoint {

    private final ExamQuestionRepository questions;
    private final ExamQuestionRevisionRepository revisions;

    public ExamEditsEndpoint(ExamQuestionRepository questions, ExamQuestionRevisionRepository revisions) {
        this.questions = questions;
        this.revisions = revisions;
    }

    /** Modification en attente de report dans un fichier relu. */
    public record Edit(String courseId, String questionId, String kind, Map<String, Object> base,
                       Map<String, Object> edited, List<String> changedFields, String fingerprint,
                       Instant firstSeenAt) {
    }

    /** Document renvoyé : {@code edits} triées par cours puis position. */
    public record Report(int count, List<Edit> edits) {
    }

    @ReadOperation
    public Report edits() {
        Map<String, ExamQuestionRevision> journal = new HashMap<>();
        revisions.findAll().forEach(r -> journal.put(r.id(), r));
        List<Edit> edits = new ArrayList<>();
        questions.findAll().stream()
                .filter(q -> q.editedInDatabase() || q.sourceSha256() == null)
                .sorted(Comparator.comparing(ExamQuestion::courseId).thenComparing(ExamQuestion::position))
                .forEach(q -> edits.add(edit(q, journal)));
        return new Report(edits.size(), edits);
    }

    static Edit edit(ExamQuestion q, Map<String, ExamQuestionRevision> journal) {
        ExamQuestionRevision base = q.sourceSha256() == null ? null
                : journal.get(ExamQuestionRevision.idOf(q.id(), q.sourceSha256()));
        ExamQuestionRevision seen = journal.get(ExamQuestionRevision.idOf(q.id(), q.fingerprint()));
        List<String> changed = base == null ? List.copyOf(ExamQuestionMerge.FIELDS.keySet())
                : ExamQuestionMerge.changedFields(base.content(), q);
        return new Edit(q.courseId(), q.questionId(), q.sourceSha256() == null ? "database-only" : "edited",
                base == null ? null : fileFormat(base.content()), fileFormat(q), changed, q.fingerprint(),
                seen == null ? null : seen.recordedAt());
    }

    /** Question au format des fichiers {@code resources/exams/<courseId>.json} (champs par défaut omis). */
    static Map<String, Object> fileFormat(ExamQuestion q) {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("id", q.questionId());
        if (q.type() != null && q.type() != ExamDefinition.QuestionType.CHOICE) {
            json.put("type", q.type().name());
        }
        json.put("prompt", q.promptEn());
        if (q.type() == null || q.type() == ExamDefinition.QuestionType.CHOICE) {
            List<Map<String, String>> options = new ArrayList<>();
            q.englishOptions().forEach(o -> {
                Map<String, String> option = new LinkedHashMap<>();
                option.put("id", o.id());
                option.put("label", o.label());
                options.add(option);
            });
            json.put("options", options);
        }
        if (q.correctOptionId() != null) {
            json.put("correctOptionId", q.correctOptionId());
        }
        if (!q.acceptedAnswers().isEmpty()) {
            json.put("acceptedAnswers", q.acceptedAnswers());
        }
        json.put("explanation", q.explanationEn());
        if (q.section() != null) {
            json.put("section", q.section());
        }
        if (!q.formerIds().isEmpty()) {
            json.put("formerIds", q.formerIds());
        }
        if (q.french() != null) {
            json.put("fr", q.french()); // story #128 : variante française (fichier i18n/fr/exams/<courseId>.json)
        }
        return json;
    }
}
