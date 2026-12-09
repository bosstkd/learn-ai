package com.learnai.glossary;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.i18n.LocalizedText;
import com.learnai.i18n.TechnicalTerms;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

/**
 * Story #140 : glossaire chargé et VALIDÉ au démarrage (fichier invalide => démarrage refusé) : équivalences
 * {@code GLOSSARY_TERMS} (défaut {@code classpath:i18n/glossary-fr.txt}) + définitions {@code GLOSSARY_DEFINITIONS}
 * (défaut {@code classpath:glossary/definitions.json}). Contenu livré, en lecture seule.
 */
@Component
public class GlossaryCatalog {

    private final Glossary glossary;

    public GlossaryCatalog(@Value("${app.glossary.terms:classpath:i18n/glossary-fr.txt}") String termsLocation,
                           @Value("${app.glossary.definitions:classpath:glossary/definitions.json}")
                           String definitionsLocation,
                           ObjectMapper json) {
        ResourceLoader loader = new DefaultResourceLoader();
        this.glossary = Glossary.of(TechnicalTerms.parse(read(loader, termsLocation)),
                definitions(json, read(loader, definitionsLocation)));
    }

    public Glossary glossary() {
        return glossary;
    }

    /** Définitions lues du JSON {@code {terms: [{term, definition: {en, fr}}]}}. */
    static List<Glossary.Definition> definitions(ObjectMapper json, String text) {
        try {
            JsonNode root = json.readTree(text);
            List<Glossary.Definition> out = new ArrayList<>();
            for (JsonNode t : root.path("terms")) {
                JsonNode d = t.path("definition");
                out.add(new Glossary.Definition(t.path("term").asText(null),
                        LocalizedText.of(d.path("en").asText(null), d.path("fr").asText(null))));
            }
            return out;
        } catch (IOException e) {
            throw new IllegalArgumentException("Invalid glossary definitions: " + e.getMessage(), e);
        }
    }

    private static String read(ResourceLoader loader, String location) {
        try (InputStream in = loader.getResource(location).getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read glossary file " + location, e);
        }
    }
}
