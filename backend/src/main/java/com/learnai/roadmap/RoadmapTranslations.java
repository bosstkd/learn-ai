package com.learnai.roadmap;

import com.learnai.i18n.TranslationConsistency;
import com.learnai.i18n.TranslationConsistency.Report;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Variante française d'une roadmap (story #128, pur) : fichier {@code i18n/fr/roadmap/<roadmapId>.json} au format
 * de {@link RoadmapDefinition} (titres et descriptions seulement ; prérequis ignorés). Tout identifiant inconnu de
 * l'anglais est une DIVERGENCE (démarrage refusé, identifiant cité) ; un texte absent est signalé (anglais servi).
 */
public final class RoadmapTranslations {

    private RoadmapTranslations() {
    }

    /** Textes français par clé ({@code roadmap}, {@code step:<id>}, {@code course:<id>}) : {titre, description}. */
    public record Texts(Map<String, String[]> byKey, Report report) {

        public static Texts none() {
            return new Texts(Map.of(), Report.empty());
        }

        public String title(String key) {
            String[] t = byKey.get(key);
            return t == null ? null : t[0];
        }

        public String description(String key) {
            String[] t = byKey.get(key);
            return t == null ? null : t[1];
        }
    }

    /**
     * Contrôle {@code fr} contre {@code en} puis indexe ses textes ({@code fr} {@code null} : rien, tout manquant).
     *
     * @throws TranslationConsistency.TranslationMismatchException identifiant inconnu ou roadmap différente
     */
    public static Texts of(RoadmapDefinition en, RoadmapDefinition fr) {
        String scope = "roadmap:" + en.id();
        if (fr == null) {
            return new Texts(Map.of(), new Report(List.of(), List.of(scope)));
        }
        List<String> errors = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        if (fr.id() != null && !fr.id().equals(en.id())) {
            errors.add(scope + ": French file describes roadmap " + fr.id());
        }
        Map<String, String[]> texts = new HashMap<>();
        texts.put("roadmap", new String[] {fr.title(), fr.description()});
        check(scope + ".title", en.title(), fr.title(), missing);
        check(scope + ".description", en.description(), fr.description(), missing);
        Map<String, RoadmapDefinition.StepDefinition> steps = new HashMap<>();
        Map<String, RoadmapDefinition.CourseDefinition> courses = new HashMap<>();
        en.steps().forEach(s -> {
            steps.put(s.id(), s);
            s.courses().forEach(c -> courses.put(c.id(), c));
        });
        if (fr.steps() != null) {
            for (RoadmapDefinition.StepDefinition s : fr.steps()) {
                RoadmapDefinition.StepDefinition english = steps.get(s.id());
                if (english == null) {
                    errors.add("step:" + s.id() + ": unknown step (not in roadmap " + en.id() + ")");
                    continue;
                }
                texts.put("step:" + s.id(), new String[] {s.title(), s.description()});
                for (RoadmapDefinition.CourseDefinition c : s.courses() == null
                        ? List.<RoadmapDefinition.CourseDefinition>of() : s.courses()) {
                    if (!courses.containsKey(c.id())) {
                        errors.add("course:" + c.id() + ": unknown course (not in roadmap " + en.id() + ")");
                        continue;
                    }
                    texts.put("course:" + c.id(), new String[] {c.title(), c.summary()});
                }
            }
        }
        en.steps().forEach(s -> {
            check("step:" + s.id() + ".title", s.title(), title(texts, "step:" + s.id()), missing);
            check("step:" + s.id() + ".description", s.description(), description(texts, "step:" + s.id()), missing);
            s.courses().forEach(c -> {
                check("course:" + c.id() + ".title", c.title(), title(texts, "course:" + c.id()), missing);
                check("course:" + c.id() + ".summary", c.summary(), description(texts, "course:" + c.id()), missing);
            });
        });
        Report report = new Report(errors, missing).requireConsistent();
        return new Texts(Map.copyOf(texts), report);
    }

    private static String title(Map<String, String[]> texts, String key) {
        String[] t = texts.get(key);
        return t == null ? null : t[0];
    }

    private static String description(Map<String, String[]> texts, String key) {
        String[] t = texts.get(key);
        return t == null ? null : t[1];
    }

    private static void check(String key, String en, String fr, List<String> missing) {
        missing.addAll(TranslationConsistency.text(key, en, fr).missing());
    }
}
