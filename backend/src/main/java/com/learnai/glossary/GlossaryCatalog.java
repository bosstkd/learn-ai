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
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

/**
 * Story #140 : glossaire chargé et VALIDÉ au démarrage (fichier invalide => démarrage refusé) : équivalences
 * {@code GLOSSARY_TERMS} (défaut {@code classpath:i18n/glossary-fr.txt}) + définitions {@code GLOSSARY_DEFINITIONS}
 * (défaut {@code classpath:glossary/definitions.json}).
 * <p>
 * Story #145 : {@link #glossary()} = glossaire SERVI = fichiers + termes saisis en ligne ({@link GlossaryTermEdit},
 * collection {@code glossary_terms}) ; relu au plus une fois par {@code GLOSSARY_CACHE_TTL} (PT10S, PT0S = à chaque
 * appel) et aussitôt après une écriture de cette instance ({@link #evict()}). {@link #shipped()} = fichiers seuls
 * (source des contrôles de traduction des leçons, {@code TechnicalTerms}).
 */
@Component
public class GlossaryCatalog {

    /** Story #148 : fichier d'exclusions du surlignage par leçon par défaut. */
    public static final String DEFAULT_HIGHLIGHT_EXCLUSIONS = "classpath:glossary/highlight-exclusions.txt";

    private final Glossary shipped;
    private volatile HighlightExclusions highlightExclusions;
    private final MongoTemplate mongo;
    private final Clock clock;
    private final Duration cacheTtl;
    private volatile Cached cached;
    private volatile boolean requireReview;

    private record Cached(Glossary glossary, Instant loadedAt) {
    }

    /** Fichiers seuls, sans base (tests). */
    public GlossaryCatalog(String termsLocation, String definitionsLocation, ObjectMapper json) {
        this(termsLocation, definitionsLocation, json, null, Clock.systemUTC(), Duration.ZERO);
    }

    /** Constructeur d'avant la story #148 : exclusions du surlignage livrées. */
    public GlossaryCatalog(String termsLocation, String definitionsLocation, ObjectMapper json, MongoTemplate mongo,
                           Clock clock, Duration cacheTtl) {
        this(termsLocation, definitionsLocation, json, mongo, clock, cacheTtl, DEFAULT_HIGHLIGHT_EXCLUSIONS);
    }

    @Autowired
    public GlossaryCatalog(@Value("${app.glossary.terms:classpath:i18n/glossary-fr.txt}") String termsLocation,
                           @Value("${app.glossary.definitions:classpath:glossary/definitions.json}")
                           String definitionsLocation,
                           ObjectMapper json, MongoTemplate mongo, Clock clock,
                           @Value("${app.glossary.cache-ttl:PT10S}") Duration cacheTtl,
                           @Value("${app.glossary.highlight-exclusions:" + DEFAULT_HIGHLIGHT_EXCLUSIONS + "}")
                           String highlightExclusionsLocation) {
        if (cacheTtl == null || cacheTtl.isNegative()) {
            throw new IllegalArgumentException("app.glossary.cache-ttl (GLOSSARY_CACHE_TTL) must not be negative.");
        }
        ResourceLoader loader = new DefaultResourceLoader();
        this.shipped = Glossary.of(TechnicalTerms.parse(read(loader, termsLocation)),
                definitions(json, read(loader, definitionsLocation)));
        this.highlightExclusions = highlightExclusionsLocation == null || highlightExclusionsLocation.isBlank()
                ? HighlightExclusions.none()
                : HighlightExclusions.parse(read(loader, highlightExclusionsLocation), shipped);
        this.mongo = mongo;
        this.clock = clock;
        this.cacheTtl = cacheTtl;
    }

    /** Glossaire servi (fichiers + saisies en ligne). */
    public Glossary glossary() {
        if (mongo == null) {
            return shipped;
        }
        Cached current = cached;
        Instant now = clock.instant();
        if (current == null || cacheTtl.isZero() || !now.isBefore(current.loadedAt().plus(cacheTtl))) {
            current = new Cached(shipped.withOnline(onlineEntries()), now);
            cached = current;
        }
        return current.glossary();
    }

    /**
     * Story #148 : {@code CONTENT_REQUIRE_HUMAN_REVIEW=true} => une saisie en ligne n'est SERVIE qu'avec une relecture
     * humaine à jour ({@link GlossaryTermReview}) ; sinon le terme livré (relu dans le registre) ou rien.
     */
    @Value("${app.content.require-human-review:false}")
    public void setRequireReview(boolean requireReview) {
        this.requireReview = requireReview;
        evict();
    }

    public boolean requireReview() {
        return requireReview;
    }

    /** Story #148 : relectures des saisies en ligne, par id de terme (1 requête). */
    public java.util.Map<String, GlossaryTermReview> reviews() {
        if (mongo == null) {
            return java.util.Map.of();
        }
        return mongo.findAll(GlossaryTermReview.class).stream()
                .collect(java.util.stream.Collectors.toMap(GlossaryTermReview::id, r -> r));
    }

    /** Story #148 : exclusions du surlignage par leçon. */
    public HighlightExclusions highlightExclusions() {
        return highlightExclusions;
    }

    /** Story #148 : remplace les exclusions (tests). */
    void useHighlightExclusions(HighlightExclusions exclusions) {
        this.highlightExclusions = exclusions;
    }

    /**
     * Story #148 : termes à surligner dans la leçon {@code courseId} ({@link Glossary#termsIn(java.util.Collection,
     * boolean)} sur le glossaire servi), sans ceux que la leçon emploie dans un autre sens.
     */
    public List<Glossary.Entry> termsInLesson(String courseId, java.util.Collection<String> texts, boolean french) {
        return highlightExclusions.filter(courseId, french, glossary().termsIn(texts, french));
    }

    /** Glossaire des fichiers livrés seuls. */
    public Glossary shipped() {
        return shipped;
    }

    /** Termes saisis en ligne (1 requête), dans l'ordre des id. */
    public java.util.List<GlossaryTermEdit> edits() {
        if (mongo == null) {
            return java.util.List.of();
        }
        return mongo.findAll(GlossaryTermEdit.class).stream()
                .sorted(java.util.Comparator.comparing(GlossaryTermEdit::id)).toList();
    }

    /** Oublie le glossaire en mémoire (après une écriture ; tests qui écrivent directement en base). */
    public void evict() {
        cached = null;
    }

    /**
     * Story #148 : glossaire avec TOUTES les saisies en ligne, relues ou non (vue de l'administration ; sans cache) =
     * ce qui sera servi une fois chaque saisie relue.
     */
    public Glossary withAllEdits() {
        return shipped.withOnline(entriesOf(edits()));
    }

    private static java.util.List<Glossary.Entry> entriesOf(java.util.List<GlossaryTermEdit> edits) {
        return edits.stream().flatMap(e -> {
            try {
                return java.util.stream.Stream.of(e.entry());
            } catch (RuntimeException invalid) { // document incomplet : ignoré
                return java.util.stream.Stream.<Glossary.Entry>empty();
            }
        }).toList();
    }

    private java.util.List<Glossary.Entry> onlineEntries() {
        try {
            java.util.Map<String, GlossaryTermReview> reviews = requireReview ? reviews() : java.util.Map.of();
            return entriesOf(edits().stream().filter(e -> !requireReview || reviews.containsKey(e.id())
                    && reviews.get(e.id()).covers(e)).toList());
        } catch (RuntimeException e) { // base indisponible : glossaire livré plutôt qu'une erreur sur chaque cours
            org.slf4j.LoggerFactory.getLogger(GlossaryCatalog.class)
                    .warn("Online glossary terms unavailable, serving the shipped glossary: {}", e.getMessage());
            return java.util.List.of();
        }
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
