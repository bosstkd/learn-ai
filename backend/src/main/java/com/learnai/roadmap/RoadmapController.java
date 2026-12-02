package com.learnai.roadmap;

import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class RoadmapController {

    private final RoadmapService roadmapService;

    public RoadmapController(RoadmapService roadmapService) {
        this.roadmapService = roadmapService;
    }

    /**
     * Roadmap {@code roadmapId} (défaut : {@link RoadmapService#DEFAULT_ROADMAP_ID}) avec le statut propre à
     * l'utilisateur authentifié ; 404 si elle n'existe pas.
     */
    @GetMapping("/api/roadmap")
    public RoadmapResponse roadmap(@AuthenticationPrincipal String userId,
                                   @RequestParam(name = "roadmapId", required = false) String roadmapId) {
        String id = roadmapId == null || roadmapId.isBlank() ? RoadmapService.DEFAULT_ROADMAP_ID : roadmapId.trim();
        return roadmapService.roadmapFor(userId, id);
    }

    /** Roadmaps disponibles (identifiant à passer en paramètre {@code roadmapId}). */
    @GetMapping("/api/roadmaps")
    public List<RoadmapService.RoadmapSummary> roadmaps() {
        return roadmapService.roadmaps();
    }
}
