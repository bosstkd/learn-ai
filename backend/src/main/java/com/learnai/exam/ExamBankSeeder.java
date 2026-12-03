package com.learnai.exam;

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
 * Écrit au démarrage la banque de questions de chaque examen dans {@code exam_questions}, depuis les fichiers relus
 * et validés par {@link ExamCatalog} (seule source éditoriale, versionnée et contrôlée par le registre de relecture).
 * Idempotent : seules les questions nouvelles ou modifiées sont écrites ; une question retirée du fichier (ou d'un
 * examen supprimé) est supprimée de la base. Les tirages ({@code exam_draws}) qui la visaient deviennent périmés
 * (409 à l'envoi, l'interface recharge l'examen).
 */
@Component
@Order(6)
public class ExamBankSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ExamBankSeeder.class);

    private final ExamCatalog catalog;
    private final ExamQuestionRepository repository;

    public ExamBankSeeder(ExamCatalog catalog, ExamQuestionRepository repository) {
        this.catalog = catalog;
        this.repository = repository;
    }

    @Override
    public void run(ApplicationArguments args) {
        load();
    }

    /** Synchronise la collection avec les fichiers d'examen ; renvoie le nombre de questions écrites ou supprimées. */
    public int load() {
        List<ExamQuestion> wanted = catalog.all().values().stream()
                .sorted(Comparator.comparing(ExamDefinition::courseId))
                .flatMap(exam -> ExamQuestion.bankOf(exam).stream()).toList();
        Map<String, ExamQuestion> existing = new HashMap<>();
        repository.findAll().forEach(q -> existing.put(q.id(), q));
        List<ExamQuestion> changed = wanted.stream().filter(q -> !q.equals(existing.get(q.id()))).toList();
        Set<String> wantedIds = wanted.stream().map(ExamQuestion::id).collect(Collectors.toSet());
        List<String> removed = existing.keySet().stream().filter(id -> !wantedIds.contains(id)).toList();
        if (!changed.isEmpty()) {
            repository.saveAll(changed);
        }
        if (!removed.isEmpty()) {
            repository.deleteAllById(removed);
        }
        log.info("Exam question bank: {} questions, {} written, {} removed", wanted.size(), changed.size(),
                removed.size());
        return changed.size() + removed.size();
    }
}
