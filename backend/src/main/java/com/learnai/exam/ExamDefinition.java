package com.learnai.exam;

import java.text.Normalizer;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Examen d'un cours ({@code resources/exams/<courseId>.json}) : BANQUE de questions, avec la bonne réponse et une
 * explication (rappel affiché après la correction, ancrage de l'information). Deux types de question (story #22) :
 * {@link QuestionType#CHOICE} (choix unique, {@code options} + {@code correctOptionId} ; type par défaut) et
 * {@link QuestionType#SHORT_ANSWER} (réponse tapée, comparée après {@link #normalizeAnswer} à
 * {@code acceptedAnswers}, la première étant celle montrée à la correction). Chaque passage tire
 * {@link #questionsPerAttempt()} questions de la banque ({@code ExamService.draw}, story #88).
 */
public record ExamDefinition(String courseId, List<Question> questions) {

    public static final int MIN_QUESTIONS = 3;
    public static final int MAX_QUESTIONS = 30;

    /** Bornes du nombre de questions d'un passage (story #22 : « entre 5 et 10 questions »). */
    public static final int MIN_QUESTIONS_PER_ATTEMPT = 5;
    public static final int MAX_QUESTIONS_PER_ATTEMPT = 10;

    /** Questions posées à chaque passage (toute la banque si elle est plus petite). */
    public static final int QUESTIONS_PER_ATTEMPT = 5;

    /** Longueur maximale d'une réponse courte (caractères) ; au-delà : 400. */
    public static final int MAX_SHORT_ANSWER_LENGTH = 200;

    /** Longueur maximale d'une réponse acceptée dans le fichier d'examen. */
    public static final int MAX_ACCEPTED_ANSWER_LENGTH = 40;

    /**
     * Taille minimale de la banque des examens livrés (2 x {@link #QUESTIONS_PER_ATTEMPT}) : deux passages
     * successifs peuvent ne partager aucune question. Vérifiée par {@code ExamQualityTest} (pas au démarrage : un
     * examen de test peut être plus petit).
     */
    public static final int MIN_BANK_SIZE = 2 * QUESTIONS_PER_ATTEMPT;

    /** Temps estimé pour répondre à une question (lecture, réflexion, relecture de la correction). */
    public static final int MINUTES_PER_QUESTION = 1;

    /** Nombre de questions d'un passage. */
    public int questionsPerAttempt() {
        return questions == null ? 0 : Math.min(QUESTIONS_PER_ATTEMPT, questions.size());
    }

    /** Durée estimée d'un passage de l'examen (minutes). */
    public int estimatedMinutes() {
        return questionsPerAttempt() * MINUTES_PER_QUESTION;
    }

    public enum QuestionType {
        /** Choix unique parmi {@code options}. */
        CHOICE,
        /** Réponse courte tapée par l'apprenant (quelques mots), comparée à {@code acceptedAnswers}. */
        SHORT_ANSWER
    }

    /**
     * Question de la banque. {@code type} absent = {@link QuestionType#CHOICE} ; {@code options} vide et
     * {@code correctOptionId} {@code null} pour une réponse courte ; {@code acceptedAnswers} vide pour un choix.
     */
    public record Question(String id, String prompt, List<Option> options, String correctOptionId,
                           String explanation, QuestionType type, List<String> acceptedAnswers) {

        public Question {
            type = type == null ? QuestionType.CHOICE : type;
            options = options == null ? List.of() : List.copyOf(options);
            acceptedAnswers = acceptedAnswers == null ? List.of() : List.copyOf(acceptedAnswers);
        }

        /** Question à choix unique. */
        public Question(String id, String prompt, List<Option> options, String correctOptionId, String explanation) {
            this(id, prompt, options, correctOptionId, explanation, QuestionType.CHOICE, List.of());
        }

        /** Question à réponse courte. */
        public static Question shortAnswer(String id, String prompt, List<String> acceptedAnswers,
                                           String explanation) {
            return new Question(id, prompt, List.of(), null, explanation, QuestionType.SHORT_ANSWER,
                    acceptedAnswers);
        }

        public boolean isShortAnswer() {
            return type == QuestionType.SHORT_ANSWER;
        }

        /** Réponse montrée à la correction : l'option juste, ou la première réponse acceptée. */
        public String expectedAnswer() {
            return isShortAnswer() ? acceptedAnswers.get(0) : correctOptionId;
        }

        /** La réponse donnée (identifiant d'option ou texte tapé) est-elle juste ? */
        public boolean accepts(String answer) {
            if (answer == null) {
                return false;
            }
            if (!isShortAnswer()) {
                return answer.equals(correctOptionId);
            }
            String given = normalizeAnswer(answer);
            return acceptedAnswers.stream().anyMatch(a -> normalizeAnswer(a).equals(given));
        }
    }

    private static final Pattern WRAPPING = Pattern.compile("^[`'\"\u2018\u2019\u201C\u201D]+|[`'\"\u2018\u2019\u201C\u201D]+$");
    private static final Pattern INNER_HYPHEN = Pattern.compile("(?<=\\p{L})-(?=\\p{L})");
    private static final Pattern SPACES = Pattern.compile("\\s+");

    /**
     * Forme comparée d'une réponse courte (fonction pure) : NFKC, minuscules, espaces de début/fin, guillemets ou
     * accents graves englobants, point final et {@code ()} final ignorés, trait d'union entre lettres = espace,
     * espaces multiples réduits. {@code "`len()`."} et {@code "LEN"} sont équivalents.
     */
    public static String normalizeAnswer(String answer) {
        if (answer == null) {
            return "";
        }
        String s = Normalizer.normalize(answer, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).strip();
        String previous;
        do {
            previous = s;
            s = WRAPPING.matcher(s).replaceAll("").strip();
            if (s.endsWith(".")) {
                s = s.substring(0, s.length() - 1).strip();
            }
            if (s.endsWith("()")) {
                s = s.substring(0, s.length() - 2).strip();
            }
        } while (!s.equals(previous));
        s = INNER_HYPHEN.matcher(s).replaceAll(" ");
        return SPACES.matcher(s).replaceAll(" ").strip();
    }

    public record Option(String id, String label) {
    }

    /** @throws IllegalArgumentException examen incomplet ou incohérent (le démarrage échoue) */
    public void validate(String expectedCourseId) {
        require(expectedCourseId.equals(courseId), "courseId must be the file name (" + expectedCourseId + ")");
        require(questions != null && questions.size() >= MIN_QUESTIONS && questions.size() <= MAX_QUESTIONS,
                "between " + MIN_QUESTIONS + " and " + MAX_QUESTIONS + " questions expected");
        Set<String> ids = new HashSet<>();
        for (Question q : questions) {
            require(notBlank(q.id()) && ids.add(q.id()), "question ids must be unique and not blank");
            require(notBlank(q.prompt()), "question " + q.id() + ": prompt is required");
            require(notBlank(q.explanation()), "question " + q.id() + ": explanation is required");
            if (q.isShortAnswer()) {
                validateShortAnswer(q);
                continue;
            }
            require(q.acceptedAnswers().isEmpty(), "question " + q.id() + ": acceptedAnswers is for SHORT_ANSWER");
            require(q.options().size() >= 2, "question " + q.id() + ": 2 options or more");
            Set<String> optionIds = new HashSet<>();
            Set<String> labels = new HashSet<>();
            for (Option o : q.options()) {
                require(notBlank(o.id()) && optionIds.add(o.id()) && notBlank(o.label()),
                        "question " + q.id() + ": option ids must be unique, labels not blank");
                require(labels.add(o.label().trim().toLowerCase(Locale.ROOT)),
                        "question " + q.id() + ": option labels must be unique");
            }
            require(optionIds.contains(q.correctOptionId()),
                    "question " + q.id() + ": correctOptionId must be one of the options");
        }
    }

    private static void validateShortAnswer(Question q) {
        require(q.options().isEmpty() && q.correctOptionId() == null,
                "question " + q.id() + ": a SHORT_ANSWER question has no options");
        require(!q.acceptedAnswers().isEmpty(), "question " + q.id() + ": acceptedAnswers is required");
        Set<String> normalized = new HashSet<>();
        for (String a : q.acceptedAnswers()) {
            require(notBlank(a) && a.strip().length() <= MAX_ACCEPTED_ANSWER_LENGTH,
                    "question " + q.id() + ": accepted answers must be 1 to " + MAX_ACCEPTED_ANSWER_LENGTH
                            + " characters");
            require(!normalizeAnswer(a).isEmpty() && normalized.add(normalizeAnswer(a)),
                    "question " + q.id() + ": accepted answers must be distinct once normalized");
        }
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException("Invalid exam: " + message);
        }
    }
}
