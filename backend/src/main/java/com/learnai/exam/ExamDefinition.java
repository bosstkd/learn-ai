package com.learnai.exam;

import java.text.Normalizer;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Examen d'un cours ({@code resources/exams/<courseId>.json}) : BANQUE de questions, avec la bonne réponse et une
 * explication (rappel affiché après la correction, ancrage de l'information). Trois types de question (story #22, #38) :
 * {@link QuestionType#CHOICE} (choix unique, {@code options} + {@code correctOptionId} ; type par défaut) et
 * {@link QuestionType#SHORT_ANSWER} (réponse tapée, comparée après {@link #normalizeAnswer} à
 * {@code acceptedAnswers}, la première étant celle montrée à la correction) ; story #38 :
 * {@link QuestionType#TRUE_FALSE} (affirmation, options fixes True/False, {@code correctOptionId} true|false). Chaque passage tire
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
     * Story #153 (DÉCISION : seuil de 15 conservé, la story #45 demandait « au moins 10 ») : nombre de passages
     * successifs SANS AUCUNE question répétée qu'une banque minimale garantit à un apprenant qui réussit ses
     * réponses : le premier passage puis deux nouvelles tentatives (une banque de 10 ne garantit que deux passages,
     * le troisième repose forcément des questions : {@code ExamServiceTest.theMinimumBankGivesThreePassesWithout…}).
     */
    public static final int DISTINCT_PASSES = 3;

    /**
     * Taille minimale de la banque des examens livrés et seuil de PUBLICATION d'un cours en ligne (story #57 :
     * « tirées aléatoirement d'une banque d'au moins 15 questions ») = {@link #DISTINCT_PASSES} x
     * {@link #QUESTIONS_PER_ATTEMPT} = 15 (>= 10 exigé par la story #45). Vérifiée par {@code ExamQualityTest} (pas au
     * démarrage : un examen de test peut être plus petit).
     */
    public static final int MIN_BANK_SIZE = DISTINCT_PASSES * QUESTIONS_PER_ATTEMPT;

    /** Temps estimé pour répondre à une question (lecture, réflexion, relecture de la correction). */
    public static final int MINUTES_PER_QUESTION = 1;

    /** Identifiant actuel de chaque question renommée, par ancien identifiant ({@code formerIds}, story #100). */
    public java.util.Map<String, String> currentIdsByFormerId() {
        java.util.Map<String, String> current = new java.util.HashMap<>();
        if (questions != null) {
            questions.forEach(q -> q.formerIds().forEach(old -> current.putIfAbsent(old, q.id())));
        }
        return current;
    }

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
        SHORT_ANSWER,
        /**
         * Vrai/faux (story #38) : affirmation à juger ; options fixes {@link #TRUE_FALSE_OPTIONS} (absentes du
         * fichier), {@code correctOptionId} = {@code "true"} ou {@code "false"}.
         */
        TRUE_FALSE
    }

    /** Identifiant de l'option « True » d'une question vrai/faux. */
    public static final String TRUE = "true";
    /** Identifiant de l'option « False » d'une question vrai/faux. */
    public static final String FALSE = "false";
    /** Options d'une question vrai/faux (mélangées à l'affichage comme toutes les options). */
    public static final List<Option> TRUE_FALSE_OPTIONS = List.of(new Option(TRUE, "True"), new Option(FALSE, "False"));

    /**
     * Question de la banque. {@code type} absent = {@link QuestionType#CHOICE} ; {@code options} vide et
     * {@code correctOptionId} {@code null} pour une réponse courte ; {@code acceptedAnswers} vide pour un choix.
     * {@code section} (story #39) : numéro ({@code order}, à partir de 1) de la section du cours qui enseigne la
     * notion évaluée ; la correction d'une question ratée renvoie vers cette section. Facultatif pour le modèle
     * ({@code null} = pas de lien), obligatoire pour les examens livrés ({@code ExamQualityTest}, qui vérifie
     * aussi que la section existe dans le cours).
     * {@code formerIds} (story #98, facultatif) : anciens identifiants de la question quand elle a été RENOMMÉE ; la
     * flashcard tirée de la question reprend alors l'historique de révision de l'ancienne carte
     * ({@code FlashcardSeeder}). Jamais l'identifiant d'une autre question de l'examen.
     */
    public record Question(String id, String prompt, List<Option> options, String correctOptionId,
                           String explanation, QuestionType type, List<String> acceptedAnswers, Integer section,
                           List<String> formerIds,
                           @com.fasterxml.jackson.annotation.JsonInclude(
                                   com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                           Translation fr) {

        public Question {
            type = type == null ? QuestionType.CHOICE : type;
            options = options == null ? List.of() : List.copyOf(options);
            if (type == QuestionType.TRUE_FALSE && options.isEmpty()) {
                options = TRUE_FALSE_OPTIONS;
            }
            acceptedAnswers = acceptedAnswers == null ? List.of() : List.copyOf(acceptedAnswers);
            formerIds = formerIds == null ? List.of() : List.copyOf(formerIds);
            fr = fr == null || fr.isEmpty() ? null : fr;
        }

        /** Question sans variante française (story #128). */
        public Question(String id, String prompt, List<Option> options, String correctOptionId,
                        String explanation, QuestionType type, List<String> acceptedAnswers, Integer section,
                        List<String> formerIds) {
            this(id, prompt, options, correctOptionId, explanation, type, acceptedAnswers, section, formerIds, null);
        }

        /** Même question avec la variante française {@code translation} ({@code null} = aucune). */
        public Question withFr(Translation translation) {
            return new Question(id, prompt, options, correctOptionId, explanation, type, acceptedAnswers, section,
                    formerIds, translation);
        }

        /** Énoncé par langue. */
        public com.learnai.i18n.LocalizedText promptText() {
            return com.learnai.i18n.LocalizedText.of(prompt, fr == null ? null : fr.prompt());
        }

        /** Explication par langue. */
        public com.learnai.i18n.LocalizedText explanationText() {
            return com.learnai.i18n.LocalizedText.of(explanation, fr == null ? null : fr.explanation());
        }

        /** Libellé par langue de l'option {@code optionId} ({@code null} si inconnue). */
        public com.learnai.i18n.LocalizedText optionLabel(String optionId) {
            for (Option o : options) {
                if (o.id().equals(optionId)) {
                    String french = isTrueFalse() ? TRUE_FALSE_LABELS_FR.get(o.id())
                            : fr == null ? null : fr.optionLabel(o.id());
                    return com.learnai.i18n.LocalizedText.of(o.label(), french);
                }
            }
            return null;
        }

        /** Réponses acceptées par langue. */
        public com.learnai.i18n.LocalizedList acceptedAnswersText() {
            return new com.learnai.i18n.LocalizedList(acceptedAnswers, fr == null ? null : fr.acceptedAnswers());
        }

        /** Énoncé SERVI dans la langue du contenu de la requête (story #128, repli noté). */
        public String servedPrompt() {
            return com.learnai.i18n.ContentLocale.text("question:" + id + ".prompt", promptText());
        }

        /** Explication servie (story #128). */
        public String servedExplanation() {
            return com.learnai.i18n.ContentLocale.text("question:" + id + ".explanation", explanationText());
        }

        /** Options {@code ordered} (même ordre) avec leurs libellés servis (story #128). */
        public List<Option> servedOptions(List<Option> ordered) {
            return ordered.stream().map(o -> new Option(o.id(), servedLabel(o.id(), o.label()))).toList();
        }

        private String servedLabel(String optionId, String english) {
            com.learnai.i18n.LocalizedText label = optionLabel(optionId);
            return label == null ? english
                    : com.learnai.i18n.ContentLocale.text("question:" + id + ".options." + optionId, label);
        }

        /** Réponse attendue servie : première réponse acceptée de la langue servie, ou identifiant de l'option. */
        public String servedExpectedAnswer() {
            if (!isShortAnswer()) {
                return correctOptionId;
            }
            List<String> served = com.learnai.i18n.ContentLocale.list("question:" + id + ".acceptedAnswers",
                    acceptedAnswersText());
            return served.isEmpty() ? expectedAnswer() : served.get(0);
        }

        /** Libellé servi de la bonne réponse (option juste, ou première réponse acceptée). */
        public String servedExpectedLabel() {
            if (isShortAnswer()) {
                return servedExpectedAnswer();
            }
            return options.stream().filter(o -> o.id().equals(correctOptionId)).findFirst()
                    .map(o -> servedLabel(o.id(), o.label())).orElse(correctOptionId);
        }

        /** Question sans ancien identifiant. */
        public Question(String id, String prompt, List<Option> options, String correctOptionId,
                        String explanation, QuestionType type, List<String> acceptedAnswers, Integer section) {
            this(id, prompt, options, correctOptionId, explanation, type, acceptedAnswers, section, List.of());
        }

        /** Question sans section de cours associée. */
        public Question(String id, String prompt, List<Option> options, String correctOptionId,
                        String explanation, QuestionType type, List<String> acceptedAnswers) {
            this(id, prompt, options, correctOptionId, explanation, type, acceptedAnswers, null);
        }

        /** Même question, rattachée à la section {@code order} du cours. */
        public Question withSection(Integer order) {
            return new Question(id, prompt, options, correctOptionId, explanation, type, acceptedAnswers, order,
                    formerIds);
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

        /** Question vrai/faux : l'affirmation {@code prompt} est vraie si {@code correct}. */
        public static Question trueFalse(String id, String statement, boolean correct, String explanation) {
            return new Question(id, statement, List.of(), correct ? TRUE : FALSE, explanation,
                    QuestionType.TRUE_FALSE, List.of());
        }

        public boolean isTrueFalse() {
            return type == QuestionType.TRUE_FALSE;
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
            // story #128 : une réponse juste est acceptée dans toute langue fournie
            return acceptedAnswersText().all().stream().anyMatch(a -> normalizeAnswer(a).equals(given));
        }
    }

    /** Libellés français des options fixes d'une question vrai/faux (story #128). */
    public static final java.util.Map<String, String> TRUE_FALSE_LABELS_FR = java.util.Map.of(TRUE, "Vrai", FALSE, "Faux");

    /**
     * Variante française d'une question (story #128), au FORMAT DU FICHIER ({@code i18n/fr/exams/<courseId>.json}) :
     * énoncé, libellés des options (mêmes identifiants que l'anglais), explication, réponses acceptées. Tout champ
     * peut manquer (anglais servi, signalé) ; la structure (identifiants, bonne réponse) est celle de l'anglais.
     */
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
    public record Translation(String prompt, List<Option> options, String explanation, List<String> acceptedAnswers) {

        public Translation {
            prompt = blankToNull(prompt);
            explanation = blankToNull(explanation);
            options = options == null ? List.of() : List.copyOf(options);
            acceptedAnswers = acceptedAnswers == null ? List.of() : List.copyOf(acceptedAnswers);
        }

        public boolean isEmpty() {
            return prompt == null && explanation == null && acceptedAnswers.isEmpty()
                    && options.stream().allMatch(o -> o.label() == null || o.label().isBlank());
        }

        /** Libellé français de l'option {@code optionId} ({@code null} si absent). */
        public String optionLabel(String optionId) {
            return options.stream().filter(o -> o.id().equals(optionId)).map(Option::label)
                    .map(Translation::blankToNull).filter(java.util.Objects::nonNull).findFirst().orElse(null);
        }

        private static String blankToNull(String value) {
            return value == null || value.isBlank() ? null : value;
        }
    }

    private static final Pattern WRAPPING = Pattern.compile("^[`'\"\u2018\u2019\u201C\u201D]+|[`'\"\u2018\u2019\u201C\u201D]+$");
    private static final Pattern INNER_HYPHEN = Pattern.compile("(?<=\\p{L})-(?=\\p{L})");
    private static final Pattern SPACES = Pattern.compile("\\s+");
    private static final Pattern DIACRITICS = Pattern.compile("\\p{M}+");

    /**
     * Forme comparée d'une réponse courte (fonction pure) : NFKC, accents retirés (NFD, story #130), minuscules, espaces de début/fin, guillemets ou
     * accents graves englobants, point final et {@code ()} final ignorés, trait d'union entre lettres = espace,
     * espaces multiples réduits. {@code "`len()`."} et {@code "LEN"} sont équivalents.
     */
    public static String normalizeAnswer(String answer) {
        if (answer == null) {
            return "";
        }
        // Story #130 : accents ignorés (NFD puis marques diacritiques retirées) : « réseau » = « reseau ».
        String s = Normalizer.normalize(answer, Normalizer.Form.NFKC);
        s = DIACRITICS.matcher(Normalizer.normalize(s, Normalizer.Form.NFD)).replaceAll("");
        s = Normalizer.normalize(s, Normalizer.Form.NFC).toLowerCase(Locale.ROOT).strip();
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
            validateQuestion(q);
        }
        // story #128 : variantes françaises rattachées cohérentes avec l'anglais (choix, bonne réponse…)
        ExamTranslations.check("exam:" + courseId, questions).requireConsistent();
        Set<String> former = new HashSet<>();
        for (Question q : questions) {
            for (String old : q.formerIds()) {
                require(notBlank(old) && !ids.contains(old) && former.add(old), "question " + q.id()
                        + ": formerIds must be unique, not blank and never the id of a current question");
            }
        }
    }

    /**
     * Règles d'UNE question (sans les règles d'ensemble : identifiants uniques, nombre de questions, formerIds).
     *
     * @throws IllegalArgumentException question incohérente
     */
    static void validateQuestion(Question q) {
        require(notBlank(q.id()), "question ids must be unique and not blank");
        require(notBlank(q.prompt()), "question " + q.id() + ": prompt is required");
        require(notBlank(q.explanation()), "question " + q.id() + ": explanation is required");
        require(q.section() == null || q.section() >= 1,
                "question " + q.id() + ": section must be the order of a course section (1 or more)");
        if (q.isShortAnswer()) {
            validateShortAnswer(q);
            return;
        }
        require(q.acceptedAnswers().isEmpty(), "question " + q.id() + ": acceptedAnswers is for SHORT_ANSWER");
        if (q.isTrueFalse()) {
            require(q.options().equals(TRUE_FALSE_OPTIONS),
                    "question " + q.id() + ": a TRUE_FALSE question has no options of its own");
            require(TRUE.equals(q.correctOptionId()) || FALSE.equals(q.correctOptionId()),
                    "question " + q.id() + ": correctOptionId must be \"true\" or \"false\"");
            return;
        }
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
