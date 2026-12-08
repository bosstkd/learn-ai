package com.learnai.flashcard;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/** Story #126 : 404, séance de révision inconnue, déjà enregistrée ou ouverte depuis trop longtemps. */
public class ReviewSessionNotFoundException extends CodedException {

    public ReviewSessionNotFoundException() {
        super(ErrorCode.REVIEW_SESSION_NOT_FOUND);
    }
}
