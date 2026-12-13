package com.learnai.i18n;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Component;

/**
 * Fichiers des VARIANTES FRANÇAISES du contenu (story #128), rangés comme les fichiers anglais sous
 * {@code CONTENT_TRANSLATIONS_DIR} (défaut {@code classpath*:i18n/fr}) : {@code roadmap/<roadmapId>.json},
 * {@code courses/<courseId>.md}, {@code exams/<courseId>.json}, {@code recall/<courseId>.json},
 * {@code flashcards/<courseId>.json}, {@code placement/<roadmapId>.json}. Chaque fichier a le FORMAT du fichier
 * anglais correspondant ; les textes absents restent servis en anglais (repli signalé). La cohérence avec
 * l'anglais est contrôlée par {@link TranslationConsistency} au chargement (démarrage refusé si elle diverge).
 */
@Component
public class ContentTranslations {

    private final ResourcePatternResolver resolver;
    private final String root;

    public ContentTranslations(ResourcePatternResolver resolver,
                               @Value("${app.content.translations-dir:classpath*:i18n/fr}") String root) {
        this.resolver = resolver;
        this.root = root == null ? "" : root.replaceAll("/+$", "");
    }

    /** Aucun fichier de traduction (tests unitaires). */
    public static ContentTranslations none() {
        return new ContentTranslations(null, "");
    }

    /** Fichiers {@code <kind>/*.<extension>} par identifiant (nom sans extension), triés. */
    public Map<String, Resource> files(String kind, String extension) {
        Map<String, Resource> files = new TreeMap<>();
        if (resolver == null || root.isEmpty()) {
            return files;
        }
        try {
            for (Resource resource : resolver.getResources(root + "/" + kind + "/*." + extension)) {
                String name = resource.getFilename();
                if (name != null && name.endsWith("." + extension)) {
                    files.put(name.substring(0, name.length() - extension.length() - 1), resource);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot list translations " + root + "/" + kind, e);
        }
        return Collections.unmodifiableMap(files);
    }

    /** Texte des fichiers {@code <kind>/*.<extension>} par identifiant. */
    public Map<String, String> texts(String kind, String extension) {
        Map<String, String> texts = new TreeMap<>();
        files(kind, extension).forEach((id, resource) -> {
            try (InputStream in = resource.getInputStream()) {
                texts.put(id, new String(in.readAllBytes(), StandardCharsets.UTF_8));
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot read translation " + resource, e);
            }
        });
        return Collections.unmodifiableMap(texts);
    }
}
