package com.learnai.placement;

import com.learnai.placement.PlacementDefinition.GoalOption;
import com.learnai.placement.PlacementDefinition.Level;
import java.util.List;

/** Résultat (pur) de l'application des règles de positionnement à un jeu de réponses. */
public record PlacementAssessment(GoalOption goal, Level level, List<DomainAssessment> domains,
                                  List<String> coursesToValidate) {

    public record DomainAssessment(String id, String label, int selfLevel, int correctAnswers,
                                   int knowledgeQuestions, Mastery mastery) {
    }
}
