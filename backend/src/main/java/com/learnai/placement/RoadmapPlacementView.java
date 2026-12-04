package com.learnai.placement;

import java.time.Instant;

/**
 * Positionnement d'un apprenant sur une roadmap qui a un questionnaire (profil, {@code GET /api/placement/all}) :
 * {@code result} = dernier résultat ({@code null} si jamais passé), {@code skippedAt} = date à laquelle il a choisi
 * de l'ignorer ({@code null} sinon).
 */
public record RoadmapPlacementView(String roadmapId, String roadmapTitle, boolean defaultRoadmap,
                                   PlacementResponse result, Instant skippedAt) {
}
