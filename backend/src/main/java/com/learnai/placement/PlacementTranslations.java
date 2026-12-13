package com.learnai.placement;

import com.learnai.i18n.TranslationConsistency;
import com.learnai.i18n.TranslationConsistency.QuestionShape;
import com.learnai.i18n.TranslationConsistency.Report;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Variante française d'un questionnaire de positionnement (story #128, pur) : fichier
 * {@code i18n/fr/placement/<roadmapId>.json} au format de {@link PlacementDefinition}. Contrôlé contre l'anglais
 * (mêmes questions, mêmes choix, mêmes bonnes réponses, mêmes thèmes et niveaux) ; ses textes sont indexés par clé
 * ({@link #texts}) et servis par {@link QuestionnaireResponse}. Le questionnaire VERSIONNÉ en base reste l'anglais
 * (sa version = empreinte du fichier anglais) : la traduction ne change pas les résultats enregistrés.
 */
public final class PlacementTranslations {

    private PlacementTranslations() {
    }

    /** Textes français par clé, et rapport. */
    public record French(Map<String, String> texts, Report report) {

        public static French none() {
            return new French(Map.of(), Report.empty());
        }

        public String get(String key) {
            return texts.get(key);
        }
    }

    /** Textes (anglais ou français) d'un questionnaire par clé (pur). */
    static Map<String, String> texts(PlacementDefinition d) {
        Map<String, String> t = new LinkedHashMap<>();
        t.put("title", d.title());
        if (d.goalQuestion() != null) {
            t.put("goal.prompt", d.goalQuestion().prompt());
            safe(d.goalQuestion().options()).forEach(o -> t.put("goal.option." + o.id(), o.label()));
        }
        safe(d.domains()).forEach(domain -> {
            t.put("domain." + domain.id() + ".label", domain.label());
            safe(domain.knowledge()).forEach(k -> {
                t.put("q." + k.id() + ".prompt", k.prompt());
                safe(k.options()).forEach(o -> t.put("q." + k.id() + ".option." + o.id(), o.label()));
            });
        });
        safe(d.levels()).forEach(l -> {
            t.put("level." + l.id() + ".title", l.title());
            t.put("level." + l.id() + ".description", l.description());
        });
        return t;
    }

    private static <T> List<T> safe(List<T> list) {
        return list == null ? List.of() : list;
    }

    /** Questions comparées (objectif + connaissances), avec leurs choix et bonnes réponses. */
    private static List<QuestionShape> shapes(PlacementDefinition d) {
        List<QuestionShape> shapes = new ArrayList<>();
        if (d.goalQuestion() != null) {
            shapes.add(new QuestionShape(d.goalQuestion().id(), "GOAL",
                    safe(d.goalQuestion().options()).stream().map(PlacementDefinition.GoalOption::id).toList(), null,
                    false, List.of(), Map.of()));
        }
        safe(d.domains()).forEach(domain -> safe(domain.knowledge()).forEach(k -> shapes.add(new QuestionShape(
                k.id(), "KNOWLEDGE:" + domain.id(),
                safe(k.options()).stream().map(PlacementDefinition.Option::id).toList(), k.correctOptionId(), false,
                List.of(), Map.of()))));
        return shapes;
    }

    /**
     * Contrôle {@code fr} contre {@code en} et indexe ses textes.
     *
     * @throws TranslationConsistency.TranslationMismatchException structure divergente (identifiant cité)
     */
    public static French of(String roadmapId, PlacementDefinition en, PlacementDefinition fr) {
        String scope = "placement:" + roadmapId;
        Report report = TranslationConsistency.questions(scope, shapes(en), shapes(fr));
        List<String> errors = new ArrayList<>(report.errors());
        List<String> levelIds = safe(en.levels()).stream().map(PlacementDefinition.Level::id).toList();
        List<String> frLevelIds = safe(fr.levels()).stream().map(PlacementDefinition.Level::id).toList();
        if (!frLevelIds.isEmpty() && !levelIds.equals(frLevelIds)) {
            errors.add(scope + ": levels " + levelIds + " in English, " + frLevelIds + " in French");
        }
        Map<String, String> english = texts(en);
        Map<String, String> french = new HashMap<>(texts(fr));
        french.keySet().retainAll(english.keySet());
        List<String> missing = new ArrayList<>();
        english.forEach((key, value) -> missing.addAll(TranslationConsistency.text(scope + "." + key, value,
                french.get(key)).missing()));
        new Report(errors, missing).requireConsistent();
        return new French(Map.copyOf(withoutNulls(french)), new Report(List.of(), missing));
    }

    private static Map<String, String> withoutNulls(Map<String, String> map) {
        Map<String, String> clean = new HashMap<>();
        map.forEach((k, v) -> {
            if (v != null && !v.isBlank()) {
                clean.put(k, v);
            }
        });
        return clean;
    }
}
