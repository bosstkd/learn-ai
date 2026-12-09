package com.learnai.exam;

import com.learnai.exam.ExamDefinition.Question;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Banque de RAPPEL de fin de section (story #110), SÉPARÉE de la banque d'examen : les questions posées après la
 * lecture d'une section ne sont jamais tirées à l'examen (l'examen reste une preuve de compétence sur des questions
 * inédites). Fichiers livrés {@code recall/<courseId>.json} ({@link RecallFiles}) : {@code {courseId,
 * questions:[{id, section, prompt, type?, options?, correctOptionId, explanation}]}} (même format qu'une question
 * d'examen ; {@code section} obligatoire), validés au démarrage ({@link #validate}, pur).
 * <p>
 * Story #111 : la banque SERVIE est EN BASE (collection {@code recall_banks}, {@link RecallBankEntry}), importée des
 * fichiers par {@link RecallBankSeeder} et modifiable en ligne ({@link RecallBankAdmin}) : chaque lecture relit la
 * base (1 requête), toutes les instances voient la même version sans redémarrage.
 * <p>
 * Chaque question est aussi une flashcard ({@code FlashcardSeeder}, identifiant {@code courseId:recall-<id>}) :
 * une réponse de rappel est reportée dans sa répétition espacée.
 */
@Component
public class RecallBank {

    private static final Logger log = LoggerFactory.getLogger(RecallBank.class);

    /** Identifiant d'une question de rappel : slug court. */
    static final Pattern QUESTION_ID = Pattern.compile("[a-z0-9][a-z0-9-]{0,59}");

    /** Contenu d'un fichier. */
    public record RecallFile(String courseId, List<Question> questions) {
    }

    private final RecallBankRepository repository;
    private final Map<String, List<Question>> memory;

    @Autowired
    public RecallBank(RecallBankRepository repository) {
        this.repository = repository;
        this.memory = null;
    }

    /** Banque donnée, en mémoire (tests). */
    public RecallBank(Map<String, List<Question>> questions) {
        this.repository = null;
        this.memory = Map.copyOf(questions);
    }

    /** Banque vide (tests). */
    public static RecallBank none() {
        return new RecallBank(Map.of());
    }

    private static List<Question> questionsOf(RecallBankEntry entry) {
        try {
            return RecallQuestions.questions(entry.questions());
        } catch (RuntimeException e) {
            log.error("Recall bank of course '{}' is unreadable in the database, not served: {}", entry.courseId(),
                    e.getMessage());
            return List.of();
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
        // story #128 : variantes françaises rattachées cohérentes avec l'anglais (choix, bonne réponse…)
        ExamTranslations.check("recall:" + fileCourseId, file.questions()).requireConsistent();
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
            // Story #112 : une reformulation proche d'une question d'examen est refusée comme une copie exacte.
            for (Question e : exam.questions()) {
                java.util.Optional<String> reason = PromptSimilarity.paraphrase(q, e);
                require(reason.isEmpty(), where + "question " + q.id() + " paraphrases exam question " + e.id()
                        + " (" + reason.orElse("") + "): the recall bank must stay separate");
            }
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

    /** Questions de rappel d'un cours, dans l'ordre de la banque (vide sans banque). */
    public List<Question> find(String courseId) {
        if (memory != null) {
            return memory.getOrDefault(courseId, List.of());
        }
        return repository.findById(courseId).map(RecallBank::questionsOf).orElse(List.of());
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
        if (memory != null) {
            return new TreeMap<>(memory);
        }
        Map<String, List<Question>> all = new TreeMap<>();
        repository.findAll().forEach(entry -> all.put(entry.courseId(), questionsOf(entry)));
        return all;
    }
}
