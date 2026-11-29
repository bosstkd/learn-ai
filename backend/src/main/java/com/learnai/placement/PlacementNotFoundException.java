package com.learnai.placement;

/** L'apprenant n'a pas encore répondu au questionnaire de positionnement (404). */
public class PlacementNotFoundException extends RuntimeException {

    public PlacementNotFoundException() {
        super("No placement result yet.");
    }
}
