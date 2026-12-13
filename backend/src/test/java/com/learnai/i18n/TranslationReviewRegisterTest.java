package com.learnai.i18n;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Story #139 : chaque traduction française livrée (unité {@code course:<id>}, {@code roadmap:<id>},
 * {@code placement:<id>}) est tracée par une relecture À JOUR dans {@code translation-reviews.json}
 * ({@code scripts/translation-review.py}) : empreinte de la traduction ET de sa source anglaise (même calcul que le
 * script), les cinq points vérifiés. Toute modification d'un fichier français OU de sa source anglaise exige
 * {@code python3 scripts/translation-review.py record <unité> ...}. Diffusion publique ({@code LEARNAI_RELEASE=1}) :
 * relecture HUMAINE exigée partout.
 */
class TranslationReviewRegisterTest {

    static final Path RESOURCES = Path.of("src/main/resources");
    static final Path REGISTER = RESOURCES.resolve("translation-reviews.json");
    static final List<String> CHECKLIST =
            List.of("french", "meaning", "technical-terms", "accepted-answers", "code-unchanged");
    /** Story #142 : liste propre au glossaire (définitions anglaises ET françaises, équivalences). */
    static final List<String> GLOSSARY_CHECKLIST = List.of("french", "meaning", "technical-terms", "english");
    static final String GLOSSARY_UNIT = "glossary:definitions";
    static final List<String> GLOSSARY_FILES = List.of("glossary/definitions.json", "i18n/glossary-fr.txt");
    private static final List<String[]> COURSE_PARTS = List.of(new String[] {"courses", ".md"},
            new String[] {"exams", ".json"}, new String[] {"recall", ".json"}, new String[] {"flashcards", ".json"});

    /** Unités livrées : clé -> chemins relatifs à resources (traduction puis source), comme le script. */
    static Map<String, List<String>> units(Path resources) throws IOException {
        Map<String, List<String>> units = new LinkedHashMap<>();
        Path fr = resources.resolve("i18n/fr");
        for (String id : names(fr.resolve("courses"), ".md")) {
            List<String> files = new ArrayList<>();
            for (String[] part : COURSE_PARTS) {
                String rel = "i18n/fr/" + part[0] + "/" + id + part[1];
                if (Files.exists(resources.resolve(rel))) {
                    files.add(rel);
                    files.add(part[0] + "/" + id + part[1]);
                }
            }
            units.put("course:" + id, files);
        }
        for (String kind : List.of("roadmap", "placement")) {
            for (String id : names(fr.resolve(kind), ".json")) {
                units.put(kind + ":" + id, List.of("i18n/fr/" + kind + "/" + id + ".json", kind + "/" + id + ".json"));
            }
        }
        if (Files.exists(resources.resolve(GLOSSARY_FILES.get(0)))) {
            units.put(GLOSSARY_UNIT, GLOSSARY_FILES);
        }
        return units;
    }

    private static List<String> names(Path dir, String ext) throws IOException {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(dir)) {
            return files.map(f -> f.getFileName().toString()).filter(n -> n.endsWith(ext))
                    .map(n -> n.substring(0, n.length() - ext.length())).sorted().toList();
        }
    }

    /** Empreinte d'une unité : SHA-256 des lignes « chemin:sha256 » triées (fins de ligne normalisées). */
    static String unitSha256(Path resources, List<String> files) throws IOException {
        List<String> lines = new ArrayList<>();
        for (String rel : files) {
            byte[] bytes = Files.readAllBytes(resources.resolve(rel));
            String normalized = new String(bytes, StandardCharsets.ISO_8859_1).replace("\r\n", "\n");
            lines.add(rel + ":" + sha256(normalized.getBytes(StandardCharsets.ISO_8859_1)));
        }
        lines.sort(null);
        return sha256(String.join("\n", lines).getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static JsonNode register() throws IOException {
        return new ObjectMapper().readTree(REGISTER.toFile()).get("translations");
    }

    @Test
    void everyShippedFrenchTranslationHasAnUpToDateReview() throws IOException {
        Map<String, List<String>> units = units(RESOURCES);
        assertThat(units).containsKeys("course:python-oop-and-modules", "roadmap:ai-engineer", "placement:ai-engineer",
                GLOSSARY_UNIT);
        JsonNode register = register();
        List<String> problems = new ArrayList<>();
        for (Map.Entry<String, List<String>> unit : units.entrySet()) {
            JsonNode entry = register.get(unit.getKey());
            if (entry == null) {
                problems.add(unit.getKey() + ": no review");
                continue;
            }
            if (!unitSha256(RESOURCES, unit.getValue()).equals(entry.path("translationSha256").asText())) {
                problems.add(unit.getKey() + ": review outdated (python3 scripts/translation-review.py record "
                        + unit.getKey() + " ...)");
            }
            List<String> checked = new ArrayList<>();
            entry.path("checked").forEach(c -> checked.add(c.asText()));
            if (!checked.containsAll(unit.getKey().equals(GLOSSARY_UNIT) ? GLOSSARY_CHECKLIST : CHECKLIST)) {
                problems.add(unit.getKey() + ": checklist incomplete " + checked);
            }
            if (!List.of("human", "ai-assisted").contains(entry.path("reviewerKind").asText())
                    || entry.path("reviewer").asText().isBlank()) {
                problems.add(unit.getKey() + ": reviewer or reviewerKind missing");
            }
        }
        register.fieldNames().forEachRemaining(key -> {
            if (!units.containsKey(key)) {
                problems.add(key + ": entry without any shipped translation");
            }
        });
        assertThat(problems).isEmpty();
    }

    @Test
    void changingAFrenchFileOrItsEnglishSourceChangesTheFingerprint(@org.junit.jupiter.api.io.TempDir Path dir)
            throws IOException {
        Files.createDirectories(dir.resolve("i18n/fr/roadmap"));
        Files.createDirectories(dir.resolve("roadmap"));
        Files.writeString(dir.resolve("i18n/fr/roadmap/r.json"), "{\"title\":\"Titre\"}\r\n");
        Files.writeString(dir.resolve("roadmap/r.json"), "{\"title\":\"Title\"}\n");
        List<String> files = units(dir).get("roadmap:r");
        String before = unitSha256(dir, files);
        Files.writeString(dir.resolve("i18n/fr/roadmap/r.json"), "{\"title\":\"Titre\"}\n");
        assertThat(unitSha256(dir, files)).as("line endings ignored").isEqualTo(before);
        Files.writeString(dir.resolve("roadmap/r.json"), "{\"title\":\"New title\"}\n");
        assertThat(unitSha256(dir, files)).as("English source changed").isNotEqualTo(before);
        // même calcul que scripts/translation-review.py (valeur de référence calculée par le script)
        Files.writeString(dir.resolve("roadmap/r.json"), "{\"title\":\"Title\"}\n");
        assertThat(unitSha256(dir, files))
                .isEqualTo(sha256(("i18n/fr/roadmap/r.json:" + sha256("{\"title\":\"Titre\"}\n".getBytes(
                        StandardCharsets.UTF_8)) + "\nroadmap/r.json:" + sha256("{\"title\":\"Title\"}\n".getBytes(
                        StandardCharsets.UTF_8))).getBytes(StandardCharsets.UTF_8)));
    }

    /**
     * Story #139 (dette « traductions partielles ») : TOUT contenu anglais livré a sa variante française (leçons,
     * examens, questions de rappel, flashcards rédigées, roadmap, positionnement) ; un nouveau fichier anglais sans
     * traduction fait échouer ce test (le contenu serait servi en anglais avec la mention de repli).
     */
    @Test
    void everyShippedEnglishContentFileHasItsFrenchTranslation() throws IOException {
        List<String> missing = new ArrayList<>();
        int checked = 0;
        for (String[] part : List.of(new String[] {"courses", ".md"}, new String[] {"exams", ".json"},
                new String[] {"recall", ".json"}, new String[] {"flashcards", ".json"},
                new String[] {"roadmap", ".json"}, new String[] {"placement", ".json"})) {
            for (String id : names(RESOURCES.resolve(part[0]), part[1])) {
                checked++;
                if (!Files.exists(RESOURCES.resolve("i18n/fr/" + part[0] + "/" + id + part[1]))) {
                    missing.add(part[0] + "/" + id + part[1]);
                }
            }
        }
        assertThat(checked).isGreaterThanOrEqualTo(25 * 3 + 2);
        assertThat(missing).as("English content without French translation").isEmpty();
    }

    /** Story #160 : jetons {@code sense:<cours>:<terme anglais>} des décisions de sens (calcul du script). */
    static List<String> senseTokens(String glossary) {
        List<String> tokens = new ArrayList<>();
        java.util.regex.Pattern decision = java.util.regex.Pattern.compile(
                "^([!=])\\s*([a-z0-9]+(?:-[a-z0-9]+)*):\\s+(.+?)\\s+=\\s+(.+)$");
        for (String line : glossary.split("\n")) {
            java.util.regex.Matcher m = decision.matcher(line.strip());
            if (m.matches()) {
                String english = m.group(4).split("\\|")[0].strip().toLowerCase(java.util.Locale.ROOT);
                tokens.add("sense:" + m.group(2) + ":" + english.replaceAll("[^a-z0-9]+", "-")
                        .replaceAll("(^-|-$)", ""));
            }
        }
        return tokens;
    }

    @Test
    void storyOneSixtyEverySenseDecisionIsAnItemOfTheGlossaryReview() {
        assertThat(senseTokens("# c\n!statistique = statistic\n!llm-x: paramètres = parameters\n"
                + "=ml: mise à l'échelle|passage = Feature scaling|scaling\npoids = weights\n"))
                .containsExactly("sense:llm-x:parameters", "sense:ml:feature-scaling");
    }

    /**
     * Story #142 : les définitions du glossaire (anglais ET français, rédigées avec l'IA) sont dans le registre :
     * modifier une définition ou une équivalence rend l'unité « à relire » ; une relecture humaine doit confirmer
     * CHAQUE définition (jeton {@code definition:<id du terme>}, comme la fiche du script).
     */
    @Test
    void theGlossaryDefinitionsAreTrackedAndAHumanReviewConfirmsEachOfThem(@org.junit.jupiter.api.io.TempDir Path dir)
            throws IOException {
        JsonNode definitions = new ObjectMapper().readTree(RESOURCES.resolve(GLOSSARY_FILES.get(0)).toFile());
        List<String> ids = new ArrayList<>();
        definitions.get("terms").forEach(t -> ids.add(com.learnai.glossary.Glossary.slug(t.get("term").asText())));
        assertThat(ids).hasSize(61).doesNotHaveDuplicates();
        definitions.get("terms").forEach(t -> assertThat(t.at("/definition/fr").asText())
                .as("French definition of %s", t.get("term").asText()).isNotBlank());
        JsonNode entry = register().get(GLOSSARY_UNIT);
        assertThat(entry).as("glossary review entry").isNotNull();
        if ("human".equals(entry.path("reviewerKind").asText())) {
            List<String> confirmed = new ArrayList<>();
            entry.path("humanConfirmations").forEach(c -> confirmed.add(c.asText()));
            assertThat(confirmed).containsAll(ids.stream().map(id -> "definition:" + id).toList());
            // Story #160 : et chaque décision de sens écrite (!<id>: / =<id>:), comme la fiche du script
            assertThat(confirmed).containsAll(senseTokens(Files.readString(RESOURCES.resolve(GLOSSARY_FILES.get(1)))));
        }

        // modifier une définition OU une équivalence change l'empreinte
        Files.createDirectories(dir.resolve("glossary"));
        Files.createDirectories(dir.resolve("i18n"));
        Files.writeString(dir.resolve("glossary/definitions.json"), "{\"terms\":[]}\n");
        Files.writeString(dir.resolve("i18n/glossary-fr.txt"), "jeton = token\n");
        List<String> files = units(dir).get(GLOSSARY_UNIT);
        assertThat(files).isEqualTo(GLOSSARY_FILES);
        String before = unitSha256(dir, files);
        Files.writeString(dir.resolve("i18n/glossary-fr.txt"), "unité lexicale = token\n");
        assertThat(unitSha256(dir, files)).isNotEqualTo(before);
    }

    /** Diffusion publique : chaque traduction relue par un expert HUMAIN, chaque élément de sa fiche confirmé. */
    @Test
    void publicReleaseRequiresAHumanReviewOfEveryTranslation() throws IOException {
        Assumptions.assumeTrue(Boolean.getBoolean("learnai.release") || "1".equals(System.getenv("LEARNAI_RELEASE")),
                "not a public release build");
        List<String> notHuman = new ArrayList<>();
        register().fields().forEachRemaining(e -> {
            if (!"human".equals(e.getValue().path("reviewerKind").asText())
                    || !e.getValue().has("humanConfirmations")) {
                notHuman.add(e.getKey());
            }
        });
        assertThat(notHuman).as("translations without human review").isEmpty();
    }
}
