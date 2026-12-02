package com.learnai.placement;

import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/placement")
public class PlacementController {

    private final PlacementService placementService;

    public PlacementController(PlacementService placementService) {
        this.placementService = placementService;
    }

    /** Questions du positionnement (sans les bonnes réponses). */
    @GetMapping("/questionnaire")
    public QuestionnaireResponse questionnaire() {
        return placementService.questionnaire();
    }

    /** Dernier résultat de l'apprenant ; 404 s'il n'a jamais passé le questionnaire. */
    @GetMapping
    public PlacementResponse result(@AuthenticationPrincipal String userId) {
        return placementService.resultFor(userId);
    }

    /** Calcule le niveau de départ, valide les cours maîtrisés et remplace le résultat précédent. */
    @PostMapping
    public PlacementResponse submit(@AuthenticationPrincipal String userId, @Valid @RequestBody PlacementRequest request) {
        return placementService.submit(userId, request.answers());
    }

    /** Enregistre le choix d'ignorer le questionnaire (rien n'est validé) ; l'invitation disparaît de la roadmap. */
    @PostMapping("/skip")
    public PlacementSkipResponse skip(@AuthenticationPrincipal String userId) {
        return placementService.skip(userId);
    }
}
