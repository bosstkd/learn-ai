package com.learnai.exam;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.exam.ExamDefinition.Question;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Component;

/**
 * Banque de RAPPEL de fin de section (story #110), SÉPARÉE de la banque d'examen : les questions posées après la
 * lecture d'une section ne sont jamais tirées à l'examen (l'examen reste une preuve de compétence sur des questions
 * inédites). Motif {@code RECALL_PATTERN} (défaut {@code classpath*:recall/*.json}), un fichier par cours
 * {@code <courseId>.json} : {@code {courseId, questions:[{id, section, prompt, type?, options?, correctOptionId,
 * explanation}]}} (même format qu'une question d'examen ; {@code section} obligatoire). Lue et validée au
 * démarrage ({@link #validate}, pur) : cours sans examen, identifiant invalide ou en double, question incohérente,
 * section absente ou énoncé identique à une question de l'examen du cours => démarrage refusé.
 * <p>
 * Chaque question est aussi une flashcard ({@code FlashcardSeeder}, identifiant {@code courseId:recall-<id>}) :
 * une réponse de rappel est reportée dans sa répétition espacée.
 */
@Component
public class RecallBank {

    /** Identifiant d'une question de rappel : slug court. */
    static final Pattern QUESTION_ID = Pattern.compile("[a-z0-9][a-z0-9-]{0,59}");

    /** Contenu d'un fichier. */
    public record RecallFile(String courseId, List<Question> questions) {
    }

    private final Map<String, List<Question>> questions;

    @Autowired
    public RecallBank(ObjectMapper objectMapper, ResourcePatternResolver resolver, ExamCatalog exams,
                      @Value("${app.recall.pattern:classpath*:recall/*.json}") String pattern) throws IOException {
        Map<String, List<Question>> read = new TreeMap<>();
        for (Resource resource : resolver.getResources(pattern)) {
            String name = resource.getFilename();
            if (name == null || !name.endsWith(".json")) {
                continue;
            }
            String courseId = name.substring(0, name.length() - ".json".length());
            RecallFile file = read(objectMapper, resource);
            validate(file, courseId, exams.find(courseId).orElse(null));
            read.put(courseId, List.copyOf(file.questions()));
        }
        this.questions = Collections.unmodifiableMap(read);
    }

    /** Banque donnée (tests). */
    public RecallBank(Map<String, List<Question>> questions) {
        this.questions = Map.copyOf(questions);
    }

    /** Banque vide (tests). */
    public static RecallBank none() {
        return new RecallBank(Map.of());
    }

    private static RecallFile read(ObjectMapper objectMapper, Resource resource) {
        try (InputStream in = resource.getInputStream()) {
            return objectMapper.readValue(in, RecallFile.class);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read recall questions " + resource, e);
        }
    }

    /**
     * Règles d'un fichier (pur) ; {@code exam} = examen du cours (null : cours inconnu).
     *
     * @throws IllegalArgumentException fichier invalide (le démarrage échoue)
     */
    static void validate(RecallFile file, String fileCourseId, ExamDefinition exam) {
        String where = "recall/" + fileCourseId + ".json: ";
        require(file != null && fileCourseId.equals(file.courseId()), where + "courseId must match the file name");
        require(exam != null, where + "unknown course (no exam for " + fileCourseId + ")");
        require(file.questions() != null && !file.questions().isEmpty(), where + "at least one question is required");
        Set<String> examPrompts = new HashSet<>();
        exam.questions().forEach(q -> examPrompts.add(normalizedPrompt(q.prompt())));
        Set<String> ids = new HashSet<>();
        Set<String> prompts = new HashSet<>();
        for (Question q : file.questions()) {
            require(q != null && q.id() != null && QUESTION_ID.matcher(q.id()).matches(),
                    where + "invalid question id " + (q == null ? null : q.id()));
            require(ids.add(q.id()), where + "duplicate question id " + q.id());
            require(q.section() != null && q.section() >= 1, where + "question " + q.id() + " needs its section");
            try {
                ExamDefinition.validateQuestion(q);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(where + e.getMessage(), e);
            }
            require(q.formerIds().isEmpty(), where + "question " + q.id() + ": formerIds is not supported");
            String prompt = normalizedPrompt(q.prompt());
            require(prompts.add(prompt), where + "duplicate prompt of question " + q.id());
            require(!examPrompts.contains(prompt),
                    where + "question " + q.id() + " repeats an exam question: the recall bank must stay separate");
        }
    }

    /** Énoncé comparé : minuscules, espaces réduits. */
    static String normalizedPrompt(String prompt) {
        return prompt == null ? "" : prompt.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }

    /** Questions de rappel d'un cours, dans l'ordre du fichier (vide sans fichier). */
    public List<Question> find(String courseId) {
        return questions.getOrDefault(courseId, List.of());
    }

    /** Questions de rappel rattachées à la section {@code order} d'un cours, dans l'ordre du fichier. */
    public List<Question> questionsOfSection(String courseId, int order) {
        return find(courseId).stream().filter(q -> q.section() == order).toList();
    }

    /** Question de rappel {@code questionId} du cours. */
    public Optional<Question> question(String courseId, String questionId) {
        return find(courseId).stream().filter(q -> q.id().equals(questionId)).findFirst();
    }

    /** Banques par cours (tri alphabétique). */
    public Map<String, List<Question>> all() {
        return new TreeMap<>(questions);
    }
}
