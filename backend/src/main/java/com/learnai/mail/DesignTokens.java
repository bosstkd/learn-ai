package com.learnai.mail;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Jetons de la charte PARTAGÉS avec l'interface (story #149) : {@code design-tokens.json}, généré depuis
 * {@code frontend/src/styles/tokens.css} par {@code npm run export:tokens} (test de synchronisation côté front).
 * Couleurs, dégradés, polices et rayons des thèmes {@code light} et {@code dark}, clés sans « -- »
 * (ex. {@code color-primary}). Lu par {@link EmailHtml} (emails HTML, story #152) : aucune couleur en dur côté serveur.
 */
public final class DesignTokens {

    public static final String RESOURCE = "/design-tokens.json";
    public static final String FORMAT = "learnai-design-tokens/1";

    private final Map<String, Map<String, String>> themes;

    private DesignTokens(Map<String, Map<String, String>> themes) {
        this.themes = themes;
    }

    /** Lit le fichier livré (classpath) ; format inconnu => IllegalStateException. */
    public static DesignTokens load() {
        try (InputStream in = DesignTokens.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("Missing " + RESOURCE);
            }
            JsonNode root = new ObjectMapper().readTree(in);
            if (!FORMAT.equals(root.path("format").asText())) {
                throw new IllegalStateException("Unknown design tokens format: " + root.path("format").asText());
            }
            Map<String, Map<String, String>> themes = new TreeMap<>();
            root.path("themes").fields().forEachRemaining(theme -> {
                Map<String, String> values = new TreeMap<>();
                theme.getValue().fields().forEachRemaining(e -> values.put(e.getKey(), e.getValue().asText()));
                themes.put(theme.getKey(), Map.copyOf(values));
            });
            return new DesignTokens(Map.copyOf(themes));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Jetons donnés directement (tests). */
    static DesignTokens of(Map<String, Map<String, String>> themes) {
        return new DesignTokens(Map.copyOf(themes));
    }

    /** Valeur d'un jeton d'un thème ({@code light}|{@code dark}). */
    public Optional<String> value(String theme, String name) {
        return Optional.ofNullable(themes.getOrDefault(theme, Map.of()).get(name));
    }

    public Map<String, String> theme(String theme) {
        return themes.getOrDefault(theme, Map.of());
    }
}
