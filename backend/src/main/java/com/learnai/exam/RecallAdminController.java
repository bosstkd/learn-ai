package com.learnai.exam;

import com.learnai.user.UserRepository;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Story #111 : banque de rappel d'un cours, éditable en ligne (rôle ADMIN). Voir {@link RecallBankAdmin}. */
@RestController
@RequestMapping("/api/admin/recall/courses/{courseId}")
public class RecallAdminController {

    private final RecallBankAdmin admin;
    private final UserRepository users;

    public RecallAdminController(RecallBankAdmin admin, UserRepository users) {
        this.admin = admin;
        this.users = users;
    }

    @GetMapping
    public RecallBankAdmin.RecallBankView bank(@PathVariable String courseId) {
        return admin.view(courseId);
    }

    @PutMapping
    public RecallBankAdmin.RecallBankView replace(@AuthenticationPrincipal String userId, @PathVariable String courseId,
                                                  @RequestBody ExamAdminRequests.BankUpdate update) {
        return admin.replace(courseId, update, emailOf(userId));
    }

    @PostMapping("/revert")
    public RecallBankAdmin.RecallBankView revert(@AuthenticationPrincipal String userId,
                                                 @PathVariable String courseId) {
        return admin.revert(courseId, emailOf(userId));
    }

    @GetMapping("/revisions")
    public List<RecallBankAdmin.RevisionView> revisions(@PathVariable String courseId) {
        return admin.revisions(courseId);
    }

    private String emailOf(String userId) {
        return users.findById(userId).map(com.learnai.user.User::getEmail).orElse(userId);
    }
}
