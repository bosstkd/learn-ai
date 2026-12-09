package com.learnai.exam;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import com.learnai.i18n.LocalizedList;
import com.learnai.i18n.LocalizedText;
import java.util.List;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

/**
 * Question de la banque d'examen d'un cours, stockée en base (collection {@code exam_questions}) : c'est CETTE
 * collection qui fait foi (routes d'examen, durées, flashcards : {@link ExamBank}). Elle est importée au démarrage
 * par {@link ExamBankSeeder} depuis les fichiers relus {@code resources/exams/<courseId>.json} ({@link ExamCatalog}).
 * {@code id} = {@link #idOf} ({@code courseId:questionId}) ; {@code position} = ordre de la question dans le fichier.
 * Story #99 : {@code formerIds} = anciens identifiants (renommage, flashcards) ; {@code sourceSha256} = empreinte
 * ({@link #fingerprint}) de la version du FICHIER importée ({@code null} = question saisie en base, ou importée
 * avant la story #99). Une question modifiée directement en base garde son {@code sourceSha256} : l'import ne la
 * remplace que si le fichier change à son tour.
 * Story #128 : les TEXTES (énoncé, libellés des options, explication, réponses acceptées) sont stockés par langue
 * ({@link LocalizedText} {@code {en, fr}}, {@link LocalizedList}) ; identifiants, options (identifiants) et bonne
 * réponse restent uniques. L'empreinte d'une question sans variante française est celle d'avant la story.
 */
@Document(collection = "exam_questions")
@CompoundIndex(name = "ix_exam_questions_course_position", def = "{'courseId': 1, 'position': 1}")
public record ExamQuestion(@Id String id, String courseId, String questionId, int position,
                           ExamDefinition.QuestionType type, @Field("prompt") LocalizedText promptText,
                           @Field("options") List<Choice> choices, String correctOptionId,
                           @Field("acceptedAnswers") LocalizedList acceptedAnswersText,
                           @Field("explanation") LocalizedText explanationText,
                           Integer section, List<String> formerIds, String sourceSha256) {

    /** Option stockée : identifiant unique, libellé par langue (story #128). */
    public record Choice(String id, LocalizedText label) {

        public static Choice of(ExamDefinition.Option option, String frenchLabel) {
            return new Choice(option.id(), LocalizedText.of(option.label(), frenchLabel));
        }

        public ExamDefinition.Option english() {
            return new ExamDefinition.Option(id, LocalizedText.englishOf(label));
        }
    }

    public ExamQuestion {
        choices = choices == null ? List.of() : List.copyOf(choices);
        acceptedAnswersText = acceptedAnswersText == null ? LocalizedList.empty() : acceptedAnswersText;
        formerIds = formerIds == null ? List.of() : List.copyOf(formerIds);
    }

    /** Question en anglais seul (textes simples). */
    public ExamQuestion(String id, String courseId, String questionId, int position,
                        ExamDefinition.QuestionType type, String prompt, List<ExamDefinition.Option> options,
                        String correctOptionId, List<String> acceptedAnswers, String explanation, Integer section,
                        List<String> formerIds, String sourceSha256) {
        this(id, courseId, questionId, position, type, LocalizedText.of(prompt), choices(options, null),
                correctOptionId, LocalizedList.of(acceptedAnswers), LocalizedText.of(explanation), section,
                formerIds, sourceSha256);
    }

    /** Question sans ancien identifiant ni empreinte de fichier (saisie en base), en anglais seul. */
    public ExamQuestion(String id, String courseId, String questionId, int position,
                        ExamDefinition.QuestionType type, String prompt, List<ExamDefinition.Option> options,
                        String correctOptionId, List<String> acceptedAnswers, String explanation, Integer section) {
        this(id, courseId, questionId, position, type, prompt, options, correctOptionId, acceptedAnswers,
                explanation, section, List.of(), null);
    }

    public static String idOf(String courseId, String questionId) {
        return courseId + ":" + questionId;
    }

    /** Document de la question {@code q} (variante française comprise), avec l'empreinte {@code sourceSha256}. */
    public static ExamQuestion from(String courseId, String questionId, int position, ExamDefinition.Question q,
                                    String sourceSha256) {
        ExamDefinition.Translation fr = q.fr();
        return new ExamQuestion(idOf(courseId, questionId), courseId, questionId, position, q.type(),
                q.promptText(), choices(q.options(), fr), q.correctOptionId(), q.acceptedAnswersText(),
                q.explanationText(), q.section(), q.formerIds(), sourceSha256);
    }

    private static List<Choice> choices(List<ExamDefinition.Option> options, ExamDefinition.Translation fr) {
        return options == null ? List.of() : options.stream()
                .map(o -> Choice.of(o, fr == null ? null : fr.optionLabel(o.id()))).toList();
    }

    /** Document d'une question du fichier d'examen, empreinte du fichier comprise (calcul pur). */
    public static ExamQuestion of(String courseId, int position, ExamDefinition.Question q) {
        ExamQuestion content = from(courseId, q.id(), position, q, null);
        return content.withSource(content.fingerprint());
    }

    /** Même question, avec l'empreinte de fichier {@code sha256}. */
    public ExamQuestion withSource(String sha256) {
        return new ExamQuestion(id, courseId, questionId, position, type, promptText, choices, correctOptionId,
                acceptedAnswersText, explanationText, section, formerIds, sha256);
    }

    /** Même question à la position {@code newPosition}. */
    public ExamQuestion atPosition(int newPosition) {
        return new ExamQuestion(id, courseId, questionId, newPosition, type, promptText, choices, correctOptionId,
                acceptedAnswersText, explanationText, section, formerIds, sourceSha256);
    }

    /** Énoncé anglais (référence ; par langue : {@link #promptText}). */
    public String prompt() {
        return LocalizedText.englishOf(promptText);
    }

    /** Explication anglaise. */
    public String explanation() {
        return LocalizedText.englishOf(explanationText);
    }

    /** Options en anglais (par langue : {@link #choices}). */
    public List<ExamDefinition.Option> options() {
        return choices.stream().map(Choice::english).toList();
    }

    /** Réponses acceptées en anglais (par langue : {@link #acceptedAnswersText}). */
    public List<String> acceptedAnswers() {
        return acceptedAnswersText.en();
    }

    public String promptEn() {
        return prompt();
    }

    public String explanationEn() {
        return explanation();
    }

    public List<ExamDefinition.Option> englishOptions() {
        return options();
    }

    /** Même question avec l'énoncé anglais {@code value} (variante française gardée). */
    public ExamQuestion withPrompt(String value) {
        return new ExamQuestion(id, courseId, questionId, position, type, LocalizedText.of(value,
                promptText == null ? null : promptText.fr()), choices, correctOptionId, acceptedAnswersText,
                explanationText, section, formerIds, sourceSha256);
    }

    /** Même question avec l'explication anglaise {@code value} (variante française gardée). */
    public ExamQuestion withExplanation(String value) {
        return new ExamQuestion(id, courseId, questionId, position, type, promptText, choices, correctOptionId,
                acceptedAnswersText, LocalizedText.of(value, explanationText == null ? null : explanationText.fr()),
                section, formerIds, sourceSha256);
    }

    /** Variante française (format du fichier), {@code null} si aucune. */
    public ExamDefinition.Translation french() {
        ExamDefinition.Translation fr = new ExamDefinition.Translation(promptText == null ? null : promptText.fr(),
                choices.stream().filter(c -> c.label() != null && c.label().fr() != null)
                        .map(c -> new ExamDefinition.Option(c.id(), c.label().fr())).toList(),
                explanationText == null ? null : explanationText.fr(), acceptedAnswersText.fr());
        return fr.isEmpty() ? null : fr;
    }

    /**
     * Empreinte SHA-256 (hex) du CONTENU de la question (tout sauf {@code sourceSha256}), pur et déterministe.
     * Story #128 : forme canonique d'un texte = l'anglais seul s'il n'a pas de variante française (empreinte
     * identique à celle d'avant la story : {@link #legacyFingerprint}).
     */
    public String fingerprint() {
        return sha256(String.join("\u0000", id, courseId, questionId, String.valueOf(position),
                String.valueOf(type), String.valueOf(promptText), optionsCanonical(),
                String.valueOf(correctOptionId), String.valueOf(acceptedAnswersText), String.valueOf(explanationText),
                String.valueOf(section), String.valueOf(formerIds)));
    }

    private String optionsCanonical() {
        String english = String.valueOf(englishOptions());
        List<String> french = choices.stream()
                .map(c -> c.label() == null || c.label().fr() == null ? null : c.id() + "=" + c.label().fr())
                .filter(java.util.Objects::nonNull).toList();
        return french.isEmpty() ? english : english + "\u0001fr\u0001" + french;
    }

    /**
     * Empreinte calculée comme AVANT la story #128 (textes anglais seuls) : sert à la migration
     * {@code 014-localized-content} pour reconnaître les empreintes déjà enregistrées.
     */
    public String legacyFingerprint() {
        return sha256(String.join("\u0000", id, courseId, questionId, String.valueOf(position),
                String.valueOf(type), String.valueOf(promptEn()), String.valueOf(englishOptions()),
                String.valueOf(correctOptionId), String.valueOf(acceptedAnswersText.en()),
                String.valueOf(explanationEn()), String.valueOf(section), String.valueOf(formerIds)));
    }

    private static String sha256(String canonical) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Modifiée en base depuis son import (contenu différent de la version du fichier importée). */
    public boolean editedInDatabase() {
        return sourceSha256 != null && !sourceSha256.equals(fingerprint());
    }

    /** Documents de toute la banque d'un examen, dans l'ordre du fichier (calcul pur). */
    public static List<ExamQuestion> bankOf(ExamDefinition exam) {
        List<ExamDefinition.Question> questions = exam.questions();
        return java.util.stream.IntStream.range(0, questions.size())
                .mapToObj(i -> of(exam.courseId(), i, questions.get(i))).toList();
    }

    /** Question du modèle d'examen (anglais + variante française). */
    public ExamDefinition.Question toQuestion() {
        return new ExamDefinition.Question(questionId, prompt(), options(), correctOptionId, explanation(),
                type, acceptedAnswers(), section, formerIds, french());
    }
}
