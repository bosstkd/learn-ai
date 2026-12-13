package com.learnai.placement;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.roadmap.RoadmapService;
import java.io.IOException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Component;

/**
 * Questionnaires de positionnement, un par roadmap, lus et validés au démarrage depuis {@code PLACEMENT_PATTERN}
 * (motif de ressources ; défaut {@code classpath*:placement/*.json}) : le fichier
 * {@code <roadmapId>.json} est le questionnaire de la roadmap {@code roadmapId}. Celui de la roadmap par défaut
 * est obligatoire ; une roadmap sans fichier n'a pas de positionnement (404 sur les endpoints).
 */
@Component
public class PlacementQuestionnaires {

    private final Map<String, PlacementQuestionnaire> byRoadmap;

    @Autowired
    public PlacementQuestionnaires(ObjectMapper objectMapper, ResourcePatternResolver resolver,
                                   @Value("${app.placement.pattern}") String pattern) throws IOException {
        this(load(objectMapper, resolver.getResources(pattern)));
    }

    PlacementQuestionnaires(Map<String, PlacementQuestionnaire> byRoadmap) {
        if (!byRoadmap.containsKey(RoadmapService.DEFAULT_ROADMAP_ID)) {
            throw new IllegalStateException("Missing placement questionnaire of the default roadmap: "
                    + RoadmapService.DEFAULT_ROADMAP_ID + ".json");
        }
        this.byRoadmap = Map.copyOf(byRoadmap);
    }

    static Map<String, PlacementQuestionnaire> load(ObjectMapper objectMapper, Resource[] sources) {
        Map<String, PlacementQuestionnaire> byRoadmap = new LinkedHashMap<>();
        for (Resource source : sources) {
            PlacementQuestionnaire q = PlacementQuestionnaire.load(objectMapper, source);
            if (byRoadmap.putIfAbsent(q.roadmapId(), q) != null) {
                throw new IllegalStateException("Two placement questionnaires for roadmap " + q.roadmapId());
            }
        }
        return byRoadmap;
    }

    /** Story #128 : textes français par roadmap (fichiers {@code i18n/fr/placement/<roadmapId>.json}). */
    private Map<String, PlacementTranslations.French> french = Map.of();

    /**
     * Story #128 : lit et CONTRÔLE les variantes françaises (divergence ou roadmap sans questionnaire anglais =>
     * démarrage refusé, identifiant cité ; textes absents signalés).
     */
    @Autowired(required = false)
    public void setTranslations(com.learnai.i18n.ContentTranslations translations, ObjectMapper objectMapper) {
        Map<String, PlacementTranslations.French> read = new LinkedHashMap<>();
        translations.files("placement", "json").forEach((roadmapId, resource) -> {
            PlacementQuestionnaire english = byRoadmap.get(roadmapId);
            if (english == null) {
                throw new com.learnai.i18n.TranslationConsistency.TranslationMismatchException(java.util.List.of(
                        "placement:" + roadmapId + ": no English questionnaire for this French file"));
            }
            try (java.io.InputStream in = resource.getInputStream()) {
                PlacementTranslations.French fr = PlacementTranslations.of(roadmapId, english.definition(),
                        objectMapper.readValue(in, PlacementDefinition.class));
                if (!fr.report().missing().isEmpty()) {
                    org.slf4j.LoggerFactory.getLogger(PlacementQuestionnaires.class).warn(
                            "Placement '{}': {} French text(s) missing (English served): {}", roadmapId,
                            fr.report().missing().size(), fr.report().missing());
                }
                read.put(roadmapId, fr);
            } catch (IOException e) {
                throw new java.io.UncheckedIOException("Cannot read French placement " + roadmapId, e);
            }
        });
        this.french = Map.copyOf(read);
    }

    /** Textes français du questionnaire de la roadmap (vide si aucun). */
    public PlacementTranslations.French french(String roadmapId) {
        return french.getOrDefault(RoadmapService.roadmapIdOrDefault(roadmapId), PlacementTranslations.French.none());
    }

    /** Questionnaire de la roadmap ({@code null}/vide = roadmap par défaut), s'il existe. */
    public Optional<PlacementQuestionnaire> find(String roadmapId) {
        return Optional.ofNullable(byRoadmap.get(RoadmapService.roadmapIdOrDefault(roadmapId)));
    }

    /** @throws PlacementQuestionnaireNotFoundException la roadmap n'a pas de questionnaire (404) */
    public PlacementQuestionnaire require(String roadmapId) {
        return find(roadmapId).orElseThrow(PlacementQuestionnaireNotFoundException::new);
    }

    public PlacementQuestionnaire defaultQuestionnaire() {
        return byRoadmap.get(RoadmapService.DEFAULT_ROADMAP_ID);
    }

    public Collection<PlacementQuestionnaire> all() {
        return byRoadmap.values();
    }
}
