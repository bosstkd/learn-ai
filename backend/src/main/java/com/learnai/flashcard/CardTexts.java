package com.learnai.flashcard;

import java.util.List;

/**
 * Story #132 : textes de cartes déjà affichées, relus dans la langue de la requête ({@code GET /api/reviews/cards}).
 * Une carte garde UN identifiant ({@code id}) quelle que soit la langue ; seuls les textes changent (la réponse porte
 * aussi {@code localization}, clés {@code card:<id>.front|back|explanation} en repli anglais).
 */
public record CardTexts(String roadmapId, List<CardText> cards) {

    public record CardText(String id, String courseId, String courseTitle, String front, String back,
                           String explanation) {
    }
}
