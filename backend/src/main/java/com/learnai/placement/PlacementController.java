package com.learnai.placement;

import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Positionnement par roadmap : paramètre {@code roadmapId} (absent ou vide = roadmap par défaut) ; 404
 * {@code No placement questionnaire for this roadmap.} si la roadmap n'a pas de questionnaire.
 */
@RestController
@RequestMapping("/api/placement")
public class PlacementController {

    private final PlacementService placementService;

    public PlacementController(PlacementService placementService) {
        this.placementService = placementService;
    }

    /** Questions du positionnement (sans les bonnes réponses). */
    @GetMapping("/questionnaire")
    public QuestionnaireResponse questionnaire(@RequestParam(name = "roadmapId", required = false) String roadmapId) {
        return placementService.questionnaire(roadmapId);
    }

    /** Dernier résultat de l'apprenant ; 404 s'il n'a jamais passé le questionnaire. */
    @GetMapping
    public PlacementResponse result(@AuthenticationPrincipal String userId,
                                    @RequestParam(name = "roadmapId", required = false) String roadmapId) {
        return placementService.resultFor(userId, roadmapId);
    }

    /**
     * Positionnements de l'apprenant sur toutes les roadmaps qui ont un questionnaire (profil) : résultat ou
     * {@code null}, date d'abandon éventuelle.
     */
    @GetMapping("/all")
    public java.util.List<RoadmapPlacementView> all(@AuthenticationPrincipal String userId) {
        return placementService.overview(userId);
    }

    /** Calcule le niveau de départ, valide les cours maîtrisés et remplace le résultat précédent. */
    @PostMapping
    public PlacementResponse submit(@AuthenticationPrincipal String userId,
                                    @RequestParam(name = "roadmapId", required = false) String roadmapId,
                                    @Valid @RequestBody PlacementRequest request) {
        return placementService.submit(userId, roadmapId, request.answers());
    }

    /** Enregistre le choix d'ignorer le questionnaire (rien n'est validé) ; l'invitation disparaît de la roadmap. */
    @PostMapping("/skip")
    public PlacementSkipResponse skip(@AuthenticationPrincipal String userId,
                                      @RequestParam(name = "roadmapId", required = false) String roadmapId) {
        return placementService.skip(userId, roadmapId);
    }
}
