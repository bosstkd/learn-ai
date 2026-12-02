package com.learnai.placement;

/** La roadmap demandée n'a pas de questionnaire de positionnement (404). */
public class PlacementQuestionnaireNotFoundException extends RuntimeException {

    public PlacementQuestionnaireNotFoundException() {
        super("No placement questionnaire for this roadmap.");
    }
}
