package com.learnai.exam;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.course.CourseTranslations;
import com.learnai.i18n.TranslationConsistency;
import com.learnai.i18n.TranslationConsistency.QuestionShape;
import com.learnai.i18n.TranslationConsistency.Report;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.core.io.Resource;

/**
 * Variantes françaises des questions d'examen et de rappel (story #128, calculs purs) : lecture d'un fichier
 * {@code i18n/fr/exams|recall/<courseId>.json} (même format que l'anglais, textes facultatifs), contrôle de
 * cohérence ({@link TranslationConsistency}) puis rattachement à chaque question ({@link ExamDefinition.Translation}).
 */
public final class ExamTranslations {

    private ExamTranslations() {
    }

    /** Forme anglaise d'une question. */
    public static QuestionShape shape(ExamDefinition.Question q) {
        Map<String, String> texts = new LinkedHashMap<>();
        texts.put("prompt", q.prompt());
        texts.put("explanation", q.explanation());
        if (!q.isTrueFalse()) {
            q.options().forEach(o -> texts.put("options." + o.id(), o.label()));
        }
        return new QuestionShape(q.id(), q.type().name(), q.options().stream().map(ExamDefinition.Option::id).toList(),
                q.correctOptionId(), q.isShortAnswer(), q.acceptedAnswers(), texts);
    }

    /** Forme d'une question du FICHIER français (sa propre structure, comparée à l'anglais). */
    public static QuestionShape shapeOfFile(ExamDefinition.Question fr) {
        return shape(fr);
    }

    /**
     * Forme de la variante {@code fr} RATTACHÉE à la question anglaise {@code en} (données en base, publication) :
     * même type et même bonne réponse par construction ; choix traduits inconnus = divergence.
     */
    public static QuestionShape shapeOfTranslation(ExamDefinition.Question en, ExamDefinition.Translation fr) {
        Map<String, String> texts = new LinkedHashMap<>();
        texts.put("prompt", fr == null ? null : fr.prompt());
        texts.put("explanation", fr == null ? null : fr.explanation());
        List<String> optionIds = new ArrayList<>(en.options().stream().map(ExamDefinition.Option::id).toList());
        if (!en.isTrueFalse()) {
            en.options().forEach(o -> texts.put("options." + o.id(), fr == null ? null : fr.optionLabel(o.id())));
            if (fr != null) {
                fr.options().stream().map(ExamDefinition.Option::id).filter(id -> !optionIds.contains(id))
                        .forEach(optionIds::add); // choix traduit inconnu : nombre de choix différent
            }
        }
        List<String> accepted = en.isShortAnswer()
                ? (fr == null || fr.acceptedAnswers().isEmpty() ? en.acceptedAnswers() : fr.acceptedAnswers())
                : List.of();
        return new QuestionShape(en.id(), en.type().name(), optionIds, en.correctOptionId(), en.isShortAnswer(),
                accepted, texts);
    }

    /** Contrôle des variantes rattachées aux questions {@code questions} de {@code scope} (publication). */
    public static Report check(String scope, List<ExamDefinition.Question> questions) {
        List<String> errors = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        for (ExamDefinition.Question q : questions) {
            TranslationConsistency.compare(scope + "/" + q.id(), shape(q), shapeOfTranslation(q, q.fr()), errors,
                    missing);
            if (q.fr() != null) {
                errors.addAll(codeDifferences(scope + "/" + q.id(), q, q.fr().prompt(), q.fr().explanation()));
            }
        }
        return new Report(errors, missing);
    }

    /**
     * Rattache aux questions anglaises {@code english} les textes du fichier français {@code french}
     * ({@code null} = pas de fichier : questions inchangées, tout signalé manquant).
     *
     * @throws TranslationConsistency.TranslationMismatchException fichier divergent (identifiant fautif)
     */
    public static Merged merge(String scope, List<ExamDefinition.Question> english,
                               List<ExamDefinition.Question> french) {
        Report report = TranslationConsistency.questions(scope, english.stream().map(ExamTranslations::shape).toList(),
                french == null ? null : french.stream().map(ExamTranslations::shapeOfFile).toList());
        report.requireConsistent();
        if (french == null) {
            return new Merged(english, report);
        }
        Map<String, ExamDefinition.Question> byId = new HashMap<>();
        french.forEach(q -> byId.put(q.id(), q));
        List<String> codeErrors = new ArrayList<>();
        english.forEach(q -> codeErrors.addAll(codeDifferences(scope + "/" + q.id(), q, byId.get(q.id()).prompt(),
                byId.get(q.id()).explanation())));
        new Report(codeErrors, List.of()).requireConsistent();
        List<ExamDefinition.Question> merged = english.stream().map(q -> {
            ExamDefinition.Question f = byId.get(q.id());
            return q.withFr(new ExamDefinition.Translation(f.prompt(),
                    q.isTrueFalse() ? List.of() : f.options(), f.explanation(), f.acceptedAnswers()));
        }).toList();
        return new Merged(merged, report);
    }

    /**
     * Story #130 : le CODE d'une question est le même dans les deux langues (blocs délimités de l'énoncé et de
     * l'explication ; le bouton Copier copie le même texte octet pour octet). Texte français absent = rien comparé.
     */
    static List<String> codeDifferences(String key, ExamDefinition.Question en, String frPrompt,
                                        String frExplanation) {
        List<String> errors = new ArrayList<>();
        if (frPrompt != null && !frPrompt.isBlank()
                && !CourseTranslations.codeBlocks(en.prompt()).equals(CourseTranslations.codeBlocks(frPrompt))) {
            errors.add(key + ": code blocks of the prompt differ between English and French");
        }
        if (frExplanation != null && !frExplanation.isBlank()
                && !CourseTranslations.codeBlocks(en.explanation()).equals(CourseTranslations.codeBlocks(frExplanation))) {
            errors.add(key + ": code blocks of the explanation differ between English and French");
        }
        return errors;
    }

    /** Questions avec leur variante, et rapport (manquants). */
    public record Merged(List<ExamDefinition.Question> questions, Report report) {
    }

    /** Lit un fichier de questions françaises (format d'examen, sans validation des textes). */
    public static ExamDefinition read(ObjectMapper mapper, Resource resource) {
        try (java.io.InputStream in = resource.getInputStream()) {
            return mapper.readValue(in, ExamDefinition.class);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException("Cannot read translation " + resource, e);
        }
    }
}
