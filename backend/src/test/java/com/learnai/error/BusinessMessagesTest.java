package com.learnai.error;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Story #117 : « aucun message en dur » : dans les sources principales, aucune levée d'exception MÉTIER ne contient de
 * texte littéral (seuls les noms de champ, identifiants sans espace, sont admis) ; les messages viennent de
 * {@link ErrorCode}. Les exceptions TECHNIQUES (configuration invalide, erreurs d'entrée/sortie, jamais renvoyées
 * telles quelles à l'apprenant) sont exclues.
 */
class BusinessMessagesTest {

    private static final Path SOURCES = Path.of("src/main/java/com/learnai");
    /** Exceptions techniques : jamais converties en réponse d'API (500 ou démarrage refusé). */
    private static final Set<String> TECHNICAL = Set.of("IllegalStateException", "IllegalArgumentException",
            "UncheckedIOException", "UnsupportedOperationException", "MailDeliveryException", "IOException",
            "DateTimeException", "AssertionError");
    private static final Pattern RAISE = Pattern.compile(
            "new (\\w+(?:Exception|Error))\\(|ContentAdminException\\.(?:invalid|rejected)\\(");
    private static final Pattern LITERAL = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"");
    private static final Pattern FIELD_NAME = Pattern.compile("[A-Za-z][A-Za-z0-9_.]*");

    /** Littéraux non admis dans les arguments d'une levée (pur). */
    static List<String> offendingLiterals(String source) {
        List<String> found = new ArrayList<>();
        Matcher raise = RAISE.matcher(source);
        while (raise.find()) {
            if (raise.group(1) != null && TECHNICAL.contains(raise.group(1))) {
                continue;
            }
            String args = arguments(source, raise.end());
            Matcher literal = LITERAL.matcher(args);
            while (literal.find()) {
                String text = literal.group(1);
                // Admis : nom de champ, ou séparateur sans lettre (« ; » d'une liste de détails).
                if (!FIELD_NAME.matcher(text).matches() && text.chars().anyMatch(Character::isLetter)) {
                    found.add(raise.group() + literal.group());
                }
            }
        }
        return found;
    }

    private static String arguments(String source, int start) {
        int depth = 1;
        int i = start;
        while (i < source.length() && depth > 0) {
            char c = source.charAt(i);
            if (c == '"') {
                i++;
                while (i < source.length() && source.charAt(i) != '"') {
                    i += source.charAt(i) == '\\' ? 2 : 1;
                }
            } else if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
            }
            i++;
        }
        return source.substring(start, Math.max(start, i - 1));
    }

    @Test
    void theDetectorSeesMessagesButNotFieldNames() {
        assertThat(offendingLiterals("throw new FooException(\"Something went wrong.\");")).hasSize(1);
        assertThat(offendingLiterals("throw ContentAdminException.invalid(ErrorCode.X, \"id\", \"The id is required.\");"))
                .hasSize(1);
        assertThat(offendingLiterals("throw new InvalidExamQuestionException(\"questions\", ErrorCode.Y);")).isEmpty();
        assertThat(offendingLiterals("throw new IllegalStateException(\"bad config\");")).isEmpty();
        assertThat(offendingLiterals("throw new XException(ErrorCode.Z, Map.of(\"d\", String.join(\"; \", l)));"))
                .isEmpty();
        assertThat(offendingLiterals("orElseThrow(() -> new NotFoundException(f(\"a b\")))")).hasSize(1);
    }

    @Test
    void noBusinessExceptionIsRaisedWithALiteralMessage() throws IOException {
        List<String> offending = new ArrayList<>();
        try (Stream<Path> files = Files.walk(SOURCES)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                offendingLiterals(Files.readString(file)).forEach(o -> offending.add(SOURCES.relativize(file) + ": " + o));
            }
        }
        assertThat(offending).as("use an ErrorCode instead of a literal message").isEmpty();
    }

    @Test
    void codedExceptionsNeverPassALiteralToTheirParent() throws IOException {
        List<String> offending = new ArrayList<>();
        try (Stream<Path> files = Files.walk(SOURCES)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                String source = Files.readString(file);
                if (source.contains("extends CodedException") && source.matches("(?s).*super\\(\\s*\"[^\"]*\"\\s*[,)].*")) {
                    offending.add(SOURCES.relativize(file).toString());
                }
            }
        }
        assertThat(offending).isEmpty();
    }

    @Test
    void theErrorHandlerWritesNoText() throws IOException {
        String handler = Files.readString(SOURCES.resolve("web/ApiExceptionHandler.java"));
        Matcher literal = LITERAL.matcher(handler);
        while (literal.find()) {
            assertThat(literal.group(1)).as("literal in ApiExceptionHandler").matches(FIELD_NAME);
        }
    }
}
