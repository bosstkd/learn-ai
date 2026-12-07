package com.learnai.exam;

import com.learnai.error.ErrorCode;
import com.learnai.user.UserRepository;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Relecture experte en ligne (story #103, rôle ADMIN) : éléments à confirmer, confirmation un par un, fiche cochée
 * pour {@code course-review.py confirm}. Voir {@link ExpertReviewService}.
 */
@RestController
@RequestMapping("/api/admin/reviews")
public class ExpertReviewController {

    /** Corps : empreinte de l'élément affiché (409 si changé) ; {@code confirmed} faux = retirer la confirmation. */
    public record ItemConfirmation(String sha256, Boolean confirmed) {
    }

    private final ExpertReviewService reviews;
    private final UserRepository users;

    public ExpertReviewController(ExpertReviewService reviews, UserRepository users) {
        this.reviews = reviews;
        this.users = users;
    }

    @GetMapping("/items")
    public ExpertReviewService.Items items(@RequestParam(required = false) String courseId) {
        return reviews.items(courseId);
    }

    @PutMapping("/items/{kind}/{courseId}/{questionId}")
    public ExpertReviewService.Item confirm(@AuthenticationPrincipal String userId, @PathVariable String kind,
                                            @PathVariable String courseId, @PathVariable String questionId,
                                            @RequestBody ItemConfirmation body) {
        if (body == null || body.sha256() == null || body.sha256().isBlank()) {
            throw new InvalidExamQuestionException("sha256", ErrorCode.EXAM_FINGERPRINT_REQUIRED);
        }
        return reviews.confirm(kind, courseId, questionId, body.sha256(), !Boolean.FALSE.equals(body.confirmed()),
                emailOf(userId));
    }

    /** Fiche à enregistrer sous {@code fileName} puis à passer à {@code course-review.py confirm --sheet}. */
    public record Sheet(String fileName, String content) {
    }

    /** Fiche cochée (Markdown) des éléments confirmés par l'administrateur connecté. */
    @GetMapping("/sheet")
    public Sheet sheet(@AuthenticationPrincipal String userId) {
        return new Sheet(ExpertReviewService.SHEET_FILE, reviews.sheet(emailOf(userId)));
    }

    private String emailOf(String userId) {
        return users.findById(userId).map(com.learnai.user.User::getEmail).orElse(userId);
    }
}
