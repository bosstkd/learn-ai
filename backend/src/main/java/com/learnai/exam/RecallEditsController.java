package com.learnai.exam;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Story #121 : export des banques de rappel modifiées en ligne (rôle ADMIN), à enregistrer sous
 * {@link RecallEdits#FILE_NAME} puis à passer à {@code course-review.py adopt-recall --edits}.
 */
@RestController
public class RecallEditsController {

    private final RecallBankAdmin admin;

    public RecallEditsController(RecallBankAdmin admin) {
        this.admin = admin;
    }

    @GetMapping("/api/admin/recall/edits")
    public RecallEdits.Export edits() {
        return admin.edits();
    }
}
