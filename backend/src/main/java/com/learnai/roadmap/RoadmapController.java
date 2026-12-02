package com.learnai.roadmap;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/roadmap")
public class RoadmapController {

    private final RoadmapService roadmapService;

    public RoadmapController(RoadmapService roadmapService) {
        this.roadmapService = roadmapService;
    }

    /** Roadmap AI engineer avec le statut propre à l'utilisateur authentifié. */
    @GetMapping
    public RoadmapResponse roadmap(@AuthenticationPrincipal String userId) {
        return roadmapService.roadmapFor(userId);
    }
}
