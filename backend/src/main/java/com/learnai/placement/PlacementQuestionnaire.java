package com.learnai.placement;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

/** Questionnaire de positionnement chargé (et validé) au démarrage depuis {@code PLACEMENT_FILE}. */
@Component
public class PlacementQuestionnaire {

    private final PlacementDefinition definition;

    public PlacementQuestionnaire(ObjectMapper objectMapper,
                                  @Value("${app.placement.questionnaire-file}") Resource source) {
        this.definition = read(objectMapper, source);
    }

    static PlacementDefinition read(ObjectMapper objectMapper, Resource source) {
        try (InputStream in = source.getInputStream()) {
            PlacementDefinition d = objectMapper.readValue(in, PlacementDefinition.class);
            d.validate();
            return d;
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read placement questionnaire " + source, e);
        }
    }

    public PlacementDefinition definition() {
        return definition;
    }
}
