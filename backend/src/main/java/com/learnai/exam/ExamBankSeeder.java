package com.learnai.exam;

import com.learnai.roadmap.RoadmapCatalog;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * IMPORTE au démarrage les fichiers d'examen relus et validés par {@link ExamCatalog} dans la banque EN BASE
 * ({@code exam_questions}), qui fait foi ensuite (story #99 : la base n'est plus écrasée à chaque démarrage).
 * Règle par question ({@link #plan}, pur), d'après l'empreinte du fichier ({@link ExamQuestion#sourceSha256}) :
 * <ul>
 *   <li>nouvelle dans le fichier : insérée ;</li>
 *   <li>fichier inchangé depuis l'import : rien n'est écrit, même si la question a été MODIFIÉE en base ;</li>
 *   <li>fichier modifié (nouvelle version relue) : la version du fichier remplace celle de la base (WARN si la
 *   question avait aussi été modifiée en base) ;</li>
 *   <li>retirée du fichier : supprimée si elle venait d'un fichier ; une question SAISIE en base (sans empreinte)
 *   est gardée.</li>
 * </ul>
 * Les tirages ({@code exam_draws}) qui visaient une question supprimée deviennent périmés (409 à l'envoi).
 */
@Component
@Order(6)
public class ExamBankSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ExamBankSeeder.class);

    private final ExamCatalog catalog;
    private final ExamQuestionRepository repository;
    private final RoadmapCatalog structure;

    public ExamBankSeeder(ExamCatalog catalog, ExamQuestionRepository repository, RoadmapCatalog structure) {
        this.catalog = catalog;
        this.repository = repository;
        this.structure = structure;
    }

    @Override
    public void run(ApplicationArguments args) {
        load();
    }

    /** Écritures décidées par un import (pur). */
    public record Plan(List<ExamQuestion> write, List<String> delete, List<String> keptEdits,
                       List<String> overwrittenEdits) {
    }

    /**
     * Décide l'import (pur) : {@code wanted} = questions des fichiers (avec leur empreinte), {@code existing} =
     * banque en base par identifiant.
     */
    public static Plan plan(List<ExamQuestion> wanted, Map<String, ExamQuestion> existing) {
        List<ExamQuestion> write = new ArrayList<>();
        List<String> keptEdits = new ArrayList<>();
        List<String> overwrittenEdits = new ArrayList<>();
        for (ExamQuestion q : wanted) {
            ExamQuestion stored = existing.get(q.id());
            if (stored != null && q.sourceSha256().equals(stored.sourceSha256())) {
                if (stored.editedInDatabase()) {
                    keptEdits.add(q.id());
                }
                continue;
            }
            if (stored != null && stored.editedInDatabase()) {
                overwrittenEdits.add(q.id());
            }
            write.add(q);
        }
        Set<String> wantedIds = wanted.stream().map(ExamQuestion::id).collect(Collectors.toSet());
        List<String> delete = existing.values().stream()
                .filter(q -> q.sourceSha256() != null && !wantedIds.contains(q.id()))
                .map(ExamQuestion::id).sorted().toList();
        return new Plan(write, delete, keptEdits, overwrittenEdits);
    }

    /** Importe les fichiers d'examen ; renvoie le nombre de questions écrites ou supprimées. */
    public int load() {
        List<ExamQuestion> wanted = catalog.all().values().stream()
                .sorted(Comparator.comparing(ExamDefinition::courseId))
                .flatMap(exam -> ExamQuestion.bankOf(exam).stream()).toList();
        Map<String, ExamQuestion> existing = new HashMap<>();
        repository.findAll().forEach(q -> existing.put(q.id(), q));
        Plan plan = plan(wanted, existing);
        if (!plan.write().isEmpty()) {
            repository.saveAll(plan.write());
        }
        if (!plan.delete().isEmpty()) {
            repository.deleteAllById(plan.delete());
        }
        if (!plan.write().isEmpty() || !plan.delete().isEmpty()) {
            structure.evict(); // durée des examens (lue en base) dans le cache de structure
        }
        if (!plan.overwrittenEdits().isEmpty()) {
            log.warn("Exam question bank: {} question(s) edited in the database were replaced by a new version of "
                    + "their exam file: {}", plan.overwrittenEdits().size(), plan.overwrittenEdits());
        }
        log.info("Exam question bank: {} questions in the files, {} written, {} removed, {} database edit(s) kept",
                wanted.size(), plan.write().size(), plan.delete().size(), plan.keptEdits().size());
        return plan.write().size() + plan.delete().size();
    }
}
