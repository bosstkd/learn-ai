package com.learnai.course;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Component;

/**
 * État de la relecture éditoriale de chaque cours, lu au démarrage dans le registre LIVRÉ avec l'application
 * ({@code classpath:course-reviews.json}, tenu par {@code scripts/course-review.py}) : une relecture ne vaut que pour
 * la version relue (empreintes SHA-256 du cours, de son examen et de ses flashcards rédigées
 * {@code flashcards/<courseId>.json} s'il y en a (story #98), fins de ligne normalisées, comme le script).
 * <ul>
 *   <li>{@link Kind#HUMAN} : relu par un expert humain ; {@link Kind#AI_ASSISTED} : relecture assistée par IA
 *   seulement ; {@link Kind#NOT_REVIEWED} : absent du registre ou modifié depuis sa relecture.</li>
 *   <li>Exposé à l'apprenant ({@link CourseResponse#review()}) : l'interface signale un cours pas encore relu par
 *   un expert.</li>
 *   <li>{@code CONTENT_REQUIRE_HUMAN_REVIEW=true} (diffusion publique) : démarrage REFUSÉ si un cours livré n'a pas
 *   de relecture humaine de sa version actuelle (le contrôle des tests {@code LEARNAI_RELEASE=1} est ainsi aussi
 *   appliqué au déploiement).</li>
 * </ul>
 */
@Component
public class CourseReviews {

    /** Type de relecture de la version actuelle d'un cours. */
    public enum Kind { HUMAN, AI_ASSISTED, NOT_REVIEWED }

    /** Relecture d'un cours telle qu'exposée à l'apprenant ({@code reviewedAt} null si NOT_REVIEWED). */
    public record Review(Kind kind, LocalDate reviewedAt) {
        public static final Review NONE = new Review(Kind.NOT_REVIEWED, null);
    }

    private static final Logger LOG = LoggerFactory.getLogger(CourseReviews.class);

    private final Map<String, Review> reviews;
    /** Story #101 : liens question -> section confirmés par un humain, par cours puis question (empreinte). */
    private final Map<String, Map<String, String>> confirmedLinks;
    /** Story #103 : affirmations vrai/faux confirmées par un humain, par cours puis question (empreinte). */
    private final Map<String, Map<String, String>> confirmedTrueFalse;
    /** Story #111 : questions de rappel confirmées par un humain, par cours puis question (empreinte). */
    private final Map<String, Map<String, String>> confirmedRecall;

    public CourseReviews(@Value("${app.content.review-register:classpath:course-reviews.json}") String register,
                         @Value("${app.content.course-files:classpath*:courses/*.md}") String courseFiles,
                         @Value("${app.content.require-human-review:false}") boolean requireHumanReview) {
        ResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        this.reviews = load(resolver, register, courseFiles);
        this.confirmedLinks = loadConfirmedItems(resolver, register, courseFiles, reviews, "sectionLinks");
        this.confirmedTrueFalse = loadConfirmedItems(resolver, register, courseFiles, reviews,
                "trueFalseStatements");
        this.confirmedRecall = loadConfirmedItems(resolver, register, courseFiles, reviews, RECALL_GROUP);
        List<String> pending = reviews.entrySet().stream().filter(e -> e.getValue().kind() != Kind.HUMAN)
                .map(Map.Entry::getKey).toList();
        if (requireHumanReview && !pending.isEmpty()) {
            throw new IllegalStateException("CONTENT_REQUIRE_HUMAN_REVIEW=true but " + pending.size()
                    + " course(s) have no human review of their current version: " + String.join(", ", pending)
                    + ". Record it with scripts/course-review.py record <ids> --kind human.");
        }
        if (!pending.isEmpty()) {
            LOG.warn("{} of {} course(s) await a human expert review (shown to learners); "
                    + "set CONTENT_REQUIRE_HUMAN_REVIEW=true for a public release.", pending.size(), reviews.size());
        }
    }

    /** Relecture de la version actuelle du cours ({@link Review#NONE} si inconnue). */
    public Review of(String courseId) {
        return reviews.getOrDefault(courseId, Review.NONE);
    }

    /**
     * Story #101 : le lien de la question {@code questionId} vers la section {@code order} ({@code title}) a-t-il
     * été confirmé par un expert humain, POUR CE contenu (énoncé, numéro et titre de section) ? Confirmé par la
     * fiche « sheet --items » ({@code itemConfirmations.sectionLinks}) ou par une relecture humaine complète à jour
     * ({@code humanConfirmations.sectionLinks}). Une question modifiée depuis (en base, ou dans son fichier) n'est
     * plus confirmée : le lien reste une proposition automatique.
     */
    public boolean sectionLinkConfirmed(String courseId, String questionId, String prompt, int order, String title) {
        String sha = confirmedLinks.getOrDefault(courseId, Map.of()).get(questionId);
        return sha != null && sha.equals(itemSha256("link", prompt, String.valueOf(order), title));
    }

    /**
     * Story #103 : l'affirmation vrai/faux {@code questionId} (énoncé, réponse {@code true|false}, explication) a-t-elle
     * été confirmée par un expert humain pour CE contenu (fiche {@code sheet --items} ou relecture humaine à jour) ?
     */
    public boolean trueFalseConfirmed(String courseId, String questionId, String prompt, String answer,
                                      String explanation) {
        String sha = confirmedTrueFalse.getOrDefault(courseId, Map.of()).get(questionId);
        return sha != null && sha.equals(itemSha256("tf", prompt, answer, explanation));
    }

    /** Groupe du registre des questions de rappel confirmées (story #111). */
    public static final String RECALL_GROUP = "recallQuestions";

    /**
     * Story #111 : la question de RAPPEL {@code questionId} a-t-elle été confirmée par un expert humain pour CE
     * contenu ({@link #recallSha256}) : fiche {@code sheet --items}, écran Admin reporté, ou relecture humaine à jour ?
     */
    public boolean recallQuestionConfirmed(String courseId, String questionId, String sha256) {
        String sha = confirmedRecall.getOrDefault(courseId, Map.of()).get(questionId);
        return sha != null && sha.equals(sha256);
    }

    /**
     * Empreinte d'une question de rappel (story #111, même calcul que {@code course-review.py recall_sha256}) :
     * section, type ({@code CHOICE|TRUE_FALSE}), énoncé, options ({@code id) label} par ligne, aucune pour un
     * vrai/faux), réponse juste, explication.
     */
    public static String recallSha256(int section, String type, String prompt, List<String> optionLines,
                                      String answer, String explanation) {
        return hex("recall-question\n" + section + "\n" + type + "\n" + prompt + "\n"
                + String.join("\n", optionLines) + "\n" + answer + "\n" + explanation);
    }

    private static String hex(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Nombre de liens confirmés par un humain (journal, tests). */
    public int confirmedLinkCount() {
        return confirmedLinks.values().stream().mapToInt(Map::size).sum();
    }

    /**
     * Empreinte d'un élément confirmable un par un (story #99, même calcul que {@code course-review.py
     * item_sha256}) : vrai/faux ({@code tf}) = énoncé, réponse, explication ; lien ({@code link}) = énoncé, numéro
     * et titre de la section.
     */
    public static String itemSha256(String kind, String prompt, String answerOrSection, String explanationOrTitle) {
        String text = ("tf".equals(kind) ? "true-false\n" : "section-link\n") + prompt + "\n" + answerOrSection
                + "\n" + explanationOrTitle;
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Liens confirmés (pur) : {@code itemConfirmations.sectionLinks} (empreinte confirmée telle quelle) et, si la
     * relecture de la version actuelle est HUMAINE, {@code humanConfirmations.sectionLinks} (empreinte de la
     * question du fichier relu : {@code fileLinks}, question -> empreinte actuelle).
     */
    static Map<String, String> confirmedLinks(JsonNode entry, Review review, Map<String, String> fileLinks) {
        return confirmedItems(entry, review, fileLinks, "sectionLinks");
    }

    /** Éléments confirmés du groupe {@code group} ({@code sectionLinks} | {@code trueFalseStatements}), pur. */
    static Map<String, String> confirmedItems(JsonNode entry, Review review, Map<String, String> fileLinks,
                                              String group) {
        Map<String, String> confirmed = new TreeMap<>();
        if (entry == null || entry.isMissingNode()) {
            return confirmed;
        }
        if (review.kind() == Kind.HUMAN) {
            entry.path("humanConfirmations").path(group).forEach(id -> {
                String sha = fileLinks.get(id.asText());
                if (sha != null) {
                    confirmed.put(id.asText(), sha);
                }
            });
        }
        entry.path("itemConfirmations").path(group).fields().forEachRemaining(e -> {
            String sha = e.getValue().path("sha256").asText("");
            if (!sha.isEmpty() && !e.getValue().path("reviewer").asText("").isBlank()) {
                confirmed.putIfAbsent(e.getKey(), sha);
            }
        });
        return confirmed;
    }

    private static Map<String, Map<String, String>> loadConfirmedItems(ResourcePatternResolver resolver,
                                                                       String register, String courseFiles,
                                                                       Map<String, Review> reviews, String group) {
        try {
            Resource registerFile = resolver.getResource(register);
            if (!registerFile.exists()) {
                return Map.of();
            }
            JsonNode entries = new ObjectMapper().readTree(registerFile.getInputStream()).path("courses");
            Map<String, Map<String, String>> result = new TreeMap<>();
            for (Resource course : resolver.getResources(courseFiles)) {
                String name = course.getFilename();
                if (name == null || !name.endsWith(".md") || !entries.has(name.substring(0, name.length() - 3))) {
                    continue;
                }
                String id = name.substring(0, name.length() - ".md".length());
                Resource exam = resolver.getResource("classpath:exams/" + id + ".json");
                Resource recall = resolver.getResource("classpath:recall/" + id + ".json");
                Map<String, String> fileItems = RECALL_GROUP.equals(group)
                        ? (recall.exists() ? fileRecall(recall) : Map.of())
                        : !exam.exists() ? Map.of()
                        : "sectionLinks".equals(group) ? fileLinks(id, course, exam) : fileTrueFalse(exam);
                Map<String, String> confirmed = confirmedItems(entries.path(id), reviews.getOrDefault(id,
                        Review.NONE), fileItems, group);
                if (!confirmed.isEmpty()) {
                    result.put(id, confirmed);
                }
            }
            return result;
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the course review register " + register, e);
        }
    }

    /** Empreintes actuelles des liens des questions d'un examen livré (titres des sections du cours). */
    private static Map<String, String> fileLinks(String id, Resource course, Resource exam) throws IOException {
        String markdown;
        try (InputStream in = course.getInputStream()) {
            markdown = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        List<String> titles = CourseMarkdown.split(id, markdown).stream().map(CourseSection::title).toList();
        Map<String, String> links = new TreeMap<>();
        try (InputStream in = exam.getInputStream()) {
            new ObjectMapper().readTree(in).path("questions").forEach(q -> {
                if (q.hasNonNull("section")) {
                    int order = q.path("section").asInt();
                    links.put(q.path("id").asText(), itemSha256("link", q.path("prompt").asText(),
                            String.valueOf(order), order >= 1 && order <= titles.size() ? titles.get(order - 1) : ""));
                }
            });
        }
        return links;
    }

    /** Empreintes actuelles des affirmations vrai/faux d'un examen livré (story #103). */
    private static Map<String, String> fileTrueFalse(Resource exam) throws IOException {
        Map<String, String> items = new TreeMap<>();
        try (InputStream in = exam.getInputStream()) {
            new ObjectMapper().readTree(in).path("questions").forEach(q -> {
                if ("TRUE_FALSE".equals(q.path("type").asText())) {
                    items.put(q.path("id").asText(), itemSha256("tf", q.path("prompt").asText(),
                            q.path("correctOptionId").asText(), q.path("explanation").asText()));
                }
            });
        }
        return items;
    }

    /** Empreintes actuelles des questions de rappel livrées (story #111). */
    private static Map<String, String> fileRecall(Resource recall) throws IOException {
        Map<String, String> items = new TreeMap<>();
        try (InputStream in = recall.getInputStream()) {
            new ObjectMapper().readTree(in).path("questions").forEach(q -> {
                List<String> options = new ArrayList<>();
                q.path("options").forEach(o -> options.add(o.path("id").asText() + ") " + o.path("label").asText()));
                String type = q.hasNonNull("type") ? q.get("type").asText() : "CHOICE";
                items.put(q.path("id").asText(), recallSha256(q.path("section").asInt(), type,
                        q.path("prompt").asText(), "TRUE_FALSE".equals(type) ? List.of() : options,
                        q.path("correctOptionId").asText(), q.path("explanation").asText()));
            });
        }
        return items;
    }

    /** Nombre de cours par type de relecture. */
    public Map<Kind, Long> summary() {
        Map<Kind, Long> counts = new TreeMap<>();
        reviews.values().forEach(r -> counts.merge(r.kind(), 1L, Long::sum));
        return counts;
    }

    private static Map<String, Review> load(ResourcePatternResolver resolver, String register, String courseFiles) {
        try {
            Resource registerFile = resolver.getResource(register);
            JsonNode entries = registerFile.exists()
                    ? new ObjectMapper().readTree(registerFile.getInputStream()).path("courses")
                    : new ObjectMapper().createObjectNode();
            Map<String, Review> result = new TreeMap<>();
            for (Resource course : resolver.getResources(courseFiles)) {
                String name = course.getFilename();
                if (name == null || !name.endsWith(".md")) {
                    continue;
                }
                String id = name.substring(0, name.length() - ".md".length());
                Resource exam = resolver.getResource("classpath:exams/" + id + ".json");
                Resource cards = resolver.getResource("classpath:flashcards/" + id + ".json");
                Resource recall = resolver.getResource("classpath:recall/" + id + ".json");
                result.put(id, reviewOf(entries.path(id), sha256(course), exam.exists() ? sha256(exam) : null,
                        cards.exists() ? sha256(cards) : null, recall.exists() ? sha256(recall) : null));
            }
            return result;
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the course review register " + register, e);
        }
    }

    /** Relecture d'un cours sans flashcards rédigées (pure). */
    static Review reviewOf(JsonNode entry, String courseSha, String examSha) {
        return reviewOf(entry, courseSha, examSha, null);
    }

    /**
     * Relecture d'un cours (pure) : valable seulement si les empreintes enregistrées sont celles des fichiers ;
     * {@code flashcardsSha} = empreinte des flashcards rédigées (null sans fichier : l'entrée ne doit pas en avoir).
     */
    static Review reviewOf(JsonNode entry, String courseSha, String examSha, String flashcardsSha) {
        return reviewOf(entry, courseSha, examSha, flashcardsSha, null);
    }

    /**
     * Comme {@link #reviewOf(JsonNode, String, String, String)}, avec la banque de RAPPEL de fin de section
     * (story #110, {@code recall/<courseId>.json}) : {@code recallSha} null sans fichier.
     */
    static Review reviewOf(JsonNode entry, String courseSha, String examSha, String flashcardsSha, String recallSha) {
        String recordedRecall = entry == null || !entry.hasNonNull("recallSha256") ? null
                : entry.get("recallSha256").asText();
        if (!java.util.Objects.equals(recallSha, recordedRecall)) {
            return Review.NONE;
        }
        if (entry == null || entry.isMissingNode() || !courseSha.equals(entry.path("courseSha256").asText())
                || (examSha != null && !examSha.equals(entry.path("examSha256").asText()))) {
            return Review.NONE;
        }
        String recordedCards = entry.hasNonNull("flashcardsSha256") ? entry.get("flashcardsSha256").asText() : null;
        if (!java.util.Objects.equals(flashcardsSha, recordedCards)) {
            return Review.NONE;
        }
        LocalDate date;
        try {
            date = LocalDate.parse(entry.path("reviewedAt").asText());
        } catch (DateTimeParseException e) {
            return Review.NONE;
        }
        return switch (entry.path("reviewerKind").asText()) {
            case "human" -> new Review(Kind.HUMAN, date);
            case "ai-assisted" -> new Review(Kind.AI_ASSISTED, date);
            default -> Review.NONE;
        };
    }

    /** SHA-256 hexadécimal du texte, fins de ligne normalisées (même calcul que scripts/course-review.py). */
    static String sha256(Resource resource) throws IOException {
        try (InputStream in = resource.getInputStream()) {
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Identifiants des cours connus (tests). */
    List<String> courseIds() {
        return new ArrayList<>(reviews.keySet());
    }
}
