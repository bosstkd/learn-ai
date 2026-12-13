package com.learnai.placement;

import java.util.List;

/**
 * Questionnaire tel qu'affiché à l'apprenant (sans les bonnes réponses). {@code masteryThresholdPercent} :
 * score à atteindre sur un thème pour que son module soit validé.
 */
public record QuestionnaireResponse(String id, String title, int totalQuestions, int estimatedMinutes,
                                    int masteryThresholdPercent, List<Question> questions) {

    public enum Kind { GOAL, KNOWLEDGE }

    /** {@code domain} / {@code domainLabel} : {@code goal} / {@code Your goal} pour la question d'objectif. */
    public record Question(String id, String domain, String domainLabel, Kind kind, String prompt,
                           List<Choice> options) {
    }

    public record Choice(String id, String label) {
    }

    static QuestionnaireResponse of(PlacementDefinition d) {
        return of(d, PlacementTranslations.French.none());
    }

    /** Story #128 : textes servis dans la langue du contenu (variante française {@code fr}, sinon anglais). */
    static QuestionnaireResponse of(PlacementDefinition d, PlacementTranslations.French fr) {
        java.util.function.BiFunction<String, String, String> t = (key, en) -> com.learnai.i18n.ContentLocale.text(
                "placement:" + d.id() + "." + key, com.learnai.i18n.LocalizedText.of(en, fr.get(key)));
        List<Question> questions = new java.util.ArrayList<>();
        questions.add(new Question(d.goalQuestion().id(), "goal", "Your goal", Kind.GOAL,
                t.apply("goal.prompt", d.goalQuestion().prompt()),
                d.goalQuestion().options().stream()
                        .map(o -> new Choice(o.id(), t.apply("goal.option." + o.id(), o.label()))).toList()));
        for (PlacementDefinition.Domain domain : d.domains()) {
            for (var k : domain.knowledge()) {
                questions.add(new Question(k.id(), domain.id(),
                        t.apply("domain." + domain.id() + ".label", domain.label()), Kind.KNOWLEDGE,
                        t.apply("q." + k.id() + ".prompt", k.prompt()),
                        k.options().stream().map(o -> new Choice(o.id(),
                                t.apply("q." + k.id() + ".option." + o.id(), o.label()))).toList()));
            }
        }
        int minutes = (d.totalSeconds() + 59) / 60;
        return new QuestionnaireResponse(d.id(), t.apply("title", d.title()), questions.size(), minutes,
                PlacementRules.MASTERY_THRESHOLD_PERCENT, List.copyOf(questions));
    }
}
