package com.learnai.placement;

import java.util.List;

/** Questionnaire tel qu'affiché à l'apprenant (sans les bonnes réponses ni les règles). */
public record QuestionnaireResponse(String id, String title, int totalQuestions, int estimatedMinutes,
                                    List<Question> questions) {

    public enum Kind { GOAL, SELF_ASSESSMENT, KNOWLEDGE }

    /** {@code domain} / {@code domainLabel} : {@code goal} / {@code Your goal} pour la question d'objectif. */
    public record Question(String id, String domain, String domainLabel, Kind kind, String prompt,
                           List<Choice> options) {
    }

    public record Choice(String id, String label) {
    }

    static QuestionnaireResponse of(PlacementDefinition d) {
        List<Question> questions = new java.util.ArrayList<>();
        questions.add(new Question(d.goalQuestion().id(), "goal", "Your goal", Kind.GOAL, d.goalQuestion().prompt(),
                d.goalQuestion().options().stream().map(o -> new Choice(o.id(), o.label())).toList()));
        for (PlacementDefinition.Domain domain : d.domains()) {
            var self = domain.selfAssessment();
            questions.add(new Question(self.id(), domain.id(), domain.label(), Kind.SELF_ASSESSMENT, self.prompt(),
                    self.options().stream().map(o -> new Choice(o.id(), o.label())).toList()));
            for (var k : domain.knowledge()) {
                questions.add(new Question(k.id(), domain.id(), domain.label(), Kind.KNOWLEDGE, k.prompt(),
                        k.options().stream().map(o -> new Choice(o.id(), o.label())).toList()));
            }
        }
        int minutes = (d.totalSeconds() + 59) / 60;
        return new QuestionnaireResponse(d.id(), d.title(), questions.size(), minutes, List.copyOf(questions));
    }
}
