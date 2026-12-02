package com.learnai.placement;

import com.learnai.placement.PlacementDefinition.GoalOption;
import com.learnai.placement.PlacementDefinition.Level;
import java.util.List;

/** Résultat (pur) de l'application des règles de positionnement à un jeu de réponses. */
public record PlacementAssessment(GoalOption goal, Level level, List<DomainAssessment> domains,
                                  List<String> coursesToValidate) {

    /**
     * Score d'un thème : {@code correctAnswers} bonnes réponses sur {@code knowledgeQuestions},
     * {@code scorePercent} arrondi à l'entier inférieur (affichage), {@code stepId} = module concerné.
     */
    public record DomainAssessment(String id, String label, String stepId, int correctAnswers,
                                   int knowledgeQuestions, int scorePercent, Mastery mastery) {
    }
}
