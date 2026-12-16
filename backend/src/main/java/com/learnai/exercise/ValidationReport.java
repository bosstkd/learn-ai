package com.learnai.exercise;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Story #251 : lecture du résultat du harnais de validation ({@code python-runner/validate.py}), PURE. Seule une
 * ligne EXACTEMENT {@code "@@learnai-validation@@ <jeton> {json}"} portant le jeton de CETTE validation compte ;
 * toute autre sortie (programme qui affiche un faux « réussi », jeton d'une autre validation, plusieurs lignes
 * signées, statut inconnu, nombre de tests différent) est IGNORÉE : sans ligne valide, aucun test n'est réussi.
 */
public record ValidationReport(String load, List<String> tests, String loadMessage, List<String> messages,
                               String output, boolean outputTruncated) {

    /** Sans détails (tests cachés). */
    public ValidationReport(String load, List<String> tests) {
        this(load, tests, null, null, "", false);
    }

    /** Story #254 : message du test {@code i} (mode détaillé), null s'il n'y en a pas. */
    public String messageOf(int i) {
        return messages == null || i >= messages.size() ? null : messages.get(i);
    }


    public static final String MARKER = "@@learnai-validation@@";
    public static final String PASSED = "PASSED";
    /** Statuts génériques admis (ceux du harnais) ; aucun détail (nom, code, valeur attendue) n'en sort. */
    public static final Set<String> STATUSES = Set.of(PASSED, "ASSERTION", "EXCEPTION", "TIMEOUT", "MEMORY_LIMIT",
            "SYNTAX_ERROR");

    private static final ObjectMapper JSON = new ObjectMapper();

    /** Résultat signé par {@code token} pour {@code testCount} tests, vide si absent ou invalide. */
    public static Optional<ValidationReport> parse(String stdout, String token, int testCount) {
        if (stdout == null || token == null || token.isBlank()) {
            return Optional.empty();
        }
        String prefix = MARKER + " " + token + " ";
        List<String> signed = stdout.lines().filter(line -> line.startsWith(prefix)).toList();
        if (signed.size() != 1) {
            return Optional.empty(); // aucune ligne, ou une ligne de trop : on ne choisit pas
        }
        try {
            JsonNode json = JSON.readTree(signed.get(0).substring(prefix.length()));
            String load = json.path("load").asText(null);
            JsonNode list = json.path("tests");
            if (load == null || !STATUSES.contains(load) || !list.isArray() || list.size() != testCount) {
                return Optional.empty();
            }
            List<String> tests = new ArrayList<>();
            for (JsonNode node : list) {
                if (!node.isTextual() || !STATUSES.contains(node.asText())) {
                    return Optional.empty();
                }
                tests.add(node.asText());
            }
            // Story #254 : détails facultatifs (tests visibles) ; texte ou null seulement.
            List<String> messages = null;
            JsonNode given = json.path("messages");
            if (given.isArray()) {
                if (given.size() != testCount) {
                    return Optional.empty();
                }
                messages = new ArrayList<>();
                for (JsonNode node : given) {
                    messages.add(node.isTextual() ? node.asText() : null);
                }
            }
            JsonNode loadMessage = json.path("loadMessage");
            return Optional.of(new ValidationReport(load, List.copyOf(tests),
                    loadMessage.isTextual() ? loadMessage.asText() : null,
                    messages == null ? null : java.util.Collections.unmodifiableList(messages),
                    json.path("output").isTextual() ? json.path("output").asText() : "",
                    json.path("outputTruncated").asBoolean(false)));
        } catch (Exception e) {
            return Optional.empty();
        }
    }
}
