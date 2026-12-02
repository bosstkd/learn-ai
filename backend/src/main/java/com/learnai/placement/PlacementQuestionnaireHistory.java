package com.learnai.placement;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Component;

/**
 * Versions PASSÉES des questionnaires de positionnement (fichiers {@code placement-history/<roadmapId>/<date>.json},
 * {@code PLACEMENT_HISTORY_PATTERN}), reprises telles qu'elles étaient en service à partir de {@code date}.
 * Elles ne sont pas validées avec les règles actuelles (un ancien questionnaire peut avoir moins de questions) :
 * elles servent seulement à retrouver la version passée par un résultat antérieur au versionnement
 * ({@link PlacementResultVersionMigration}). Un fichier est ajouté ici AVANT de modifier un questionnaire
 * seulement si des résultats non versionnés peuvent encore exister (ce n'est plus le cas : depuis la story #74
 * chaque résultat enregistre sa version).
 */
@Component
public class PlacementQuestionnaireHistory {

    /** Questionnaire passé : roadmap, date de mise en service, contenu et version (même empreinte qu'au chargement). */
    public record Entry(String roadmapId, LocalDate since, PlacementDefinition definition, String version) {
    }

    private final List<Entry> entries;

    @Autowired
    public PlacementQuestionnaireHistory(ObjectMapper objectMapper, ResourcePatternResolver resolver,
                                         @Value("${app.placement.history-pattern:classpath*:placement-history/*/*.json}")
                                         String pattern) throws IOException {
        this(load(objectMapper, resolver.getResources(pattern)));
    }

    PlacementQuestionnaireHistory(List<Entry> entries) {
        this.entries = entries.stream().sorted(Comparator.comparing(Entry::since)).toList();
    }

    static List<Entry> load(ObjectMapper objectMapper, Resource[] sources) {
        List<Entry> entries = new ArrayList<>();
        for (Resource source : sources) {
            String name = source.getFilename();
            LocalDate since;
            try {
                since = LocalDate.parse(name == null ? "" : name.replaceFirst("\\.json$", ""));
            } catch (DateTimeParseException e) {
                throw new IllegalStateException("Placement history file must be named <yyyy-MM-dd>.json: " + source);
            }
            PlacementDefinition definition;
            try (InputStream in = source.getInputStream()) {
                definition = objectMapper.readValue(in, PlacementDefinition.class);
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot read placement history " + source, e);
            }
            entries.add(new Entry(roadmapIdOf(source), since, definition,
                    PlacementQuestionnaire.versionOf(objectMapper, definition)));
        }
        return entries;
    }

    /** {@code .../placement-history/ai-engineer/2026-11-30.json} => {@code ai-engineer} (dossier parent). */
    static String roadmapIdOf(Resource source) {
        try {
            // file:…/placement-history/ai-engineer/x.json ou jar:file:…!/BOOT-INF/classes!/placement-history/…
            String[] parts = source.getURL().toString().split("/");
            if (parts.length < 2 || parts[parts.length - 2].isBlank()) {
                throw new IllegalStateException("Placement history file must be in a <roadmapId>/ folder: " + source);
            }
            return parts[parts.length - 2];
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Versions passées de la roadmap, de la plus ancienne à la plus récente. */
    public List<Entry> of(String roadmapId) {
        return entries.stream().filter(e -> e.roadmapId().equals(roadmapId)).toList();
    }

    public List<Entry> all() {
        return entries;
    }
}
