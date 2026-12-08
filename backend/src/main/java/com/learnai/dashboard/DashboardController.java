package com.learnai.dashboard;

import com.learnai.user.LearnerTimeZones;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Tableau de bord de progression de l'apprenant authentifié (story #29). */
@RestController
public class DashboardController {

    private final DashboardService service;

    public DashboardController(DashboardService service) {
        this.service = service;
    }

    /** Roadmap {@code roadmapId} (défaut si absent) ; 404 roadmap inconnue, 400 fuseau invalide. */
    @GetMapping("/api/dashboard")
    public Dashboard dashboard(@AuthenticationPrincipal String userId,
                               @RequestParam(name = "roadmapId", required = false) String roadmapId,
                               @RequestHeader(name = LearnerTimeZones.HEADER, required = false) String timeZone) {
        return service.dashboard(userId, roadmapId, timeZone);
    }
}
