package com.learnai.placement;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.springframework.core.io.Resource;

/**
 * Questionnaire de positionnement d'une roadmap ({@code roadmapId} = nom du fichier sans {@code .json}), lu et
 * validé au démarrage par {@link PlacementQuestionnaires}.
 * {@link #version()} identifie son contenu (empreinte SHA-256 du questionnaire relu, indépendante de la mise en
 * forme du fichier) : toute modification du fichier donne une nouvelle version, enregistrée en base par
 * {@link PlacementQuestionnaireRegistry} et rappelée dans chaque résultat.
 */
public final class PlacementQuestionnaire {

    private final String roadmapId;
    private final PlacementDefinition definition;
    private final String version;

    public PlacementQuestionnaire(String roadmapId, PlacementDefinition definition, String version) {
        this.roadmapId = roadmapId;
        this.definition = definition;
        this.version = version;
    }

    /** Lit et valide {@code source} ; la roadmap est déduite du nom du fichier. */
    public static PlacementQuestionnaire load(ObjectMapper objectMapper, Resource source) {
        PlacementDefinition definition = read(objectMapper, source);
        return new PlacementQuestionnaire(roadmapIdOf(source), definition, versionOf(objectMapper, definition));
    }

    /** {@code placement/data-engineer.json} => {@code data-engineer}. */
    static String roadmapIdOf(Resource source) {
        String name = source.getFilename();
        if (name == null || !name.endsWith(".json") || name.length() == ".json".length()) {
            throw new IllegalStateException("Placement questionnaire file must be named <roadmapId>.json: " + source);
        }
        return name.substring(0, name.length() - ".json".length());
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

    static PlacementDefinition read(ObjectMapper objectMapper, Resource source) {
        try (InputStream in = source.getInputStream()) {
            PlacementDefinition d = objectMapper.readValue(in, PlacementDefinition.class);
            d.validate();
            return d;
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read placement questionnaire " + source, e);
        }
    }

    public String roadmapId() {
        return roadmapId;
    }

    public String version() {
        return version;
    }

    public PlacementDefinition definition() {
        return definition;
    }
}
