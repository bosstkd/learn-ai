package com.learnai.placement;

import java.time.Instant;

/** Réponse de {@code POST /api/placement/skip} : date à laquelle le choix d'ignorer a été enregistré. */
public record PlacementSkipResponse(Instant skippedAt) {
}
