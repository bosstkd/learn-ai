package com.learnai.placement;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

/**
 * Questionnaire de positionnement chargé (et validé) au démarrage depuis {@code PLACEMENT_FILE}.
 * {@link #version()} identifie son contenu (empreinte SHA-256 du questionnaire relu, indépendante de la mise en
 * forme du fichier) : toute modification du fichier donne une nouvelle version, enregistrée en base par
 * {@link PlacementQuestionnaireRegistry} et rappelée dans chaque résultat.
 */
@Component
public class PlacementQuestionnaire {

    private final PlacementDefinition definition;
    private final String version;

    public PlacementQuestionnaire(ObjectMapper objectMapper,
                                  @Value("${app.placement.questionnaire-file}") Resource source) {
        this.definition = read(objectMapper, source);
        this.version = versionOf(objectMapper, definition);
    }

    /** Empreinte (16 caractères hexadécimaux) du contenu du questionnaire. */
    static String versionOf(ObjectMapper objectMapper, PlacementDefinition definition) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(objectMapper.writeValueAsBytes(definition));
            return HexFormat.of().formatHex(digest, 0, 8);
        } catch (IOException | NoSuchAlgorithmException e) {
            throw new IllegalStateException("Cannot compute the placement questionnaire version", e);
        }
    }

    public String version() {
        return version;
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
