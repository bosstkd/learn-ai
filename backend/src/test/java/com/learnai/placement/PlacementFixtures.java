package com.learnai.placement;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;

/** Questionnaires réels du classpath, lus sans contexte Spring (tests unitaires). */
final class PlacementFixtures {

    static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();

    private PlacementFixtures() {
    }

    static PlacementDefinition read(String path) {
        try (InputStream in = PlacementFixtures.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("Missing " + path);
            }
            return MAPPER.readValue(in, PlacementDefinition.class);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static PlacementDefinition currentDefinition() {
        return read("placement/ai-engineer.json");
    }

    /** Questionnaire en service avant le versionnement (story #52 : 3 questions par thème). */
    static PlacementDefinition historicalDefinition() {
        return read("placement-history/ai-engineer/2026-11-30.json");
    }

    /** Premier questionnaire (story #34, en service le 2026-11-29) : auto-évaluation notée, 3 thèmes. */
    static PlacementDefinition firstDefinition() {
        return read("placement-history/ai-engineer/2026-11-29.json");
    }
}
