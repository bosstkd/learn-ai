package com.learnai.exercise;

import com.learnai.user.User;
import com.learnai.user.UserRepository;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Story #249 (ADMIN : {@code /api/admin/**} exige le rôle administrateur, 403 sinon) : tests cachés des exercices de
 * code. {@code GET /api/admin/exercises} = exercices + nombre de tests cachés ;
 * {@code GET /api/admin/exercises/{courseId}/hidden-tests} = tests cachés (nom, libellés EN/FR, code) + empreinte ;
 * {@code PUT} même chemin {@link HiddenTestsAdminService.HiddenTestsRequest} = remplace la liste (400 / 404 / 409).
 */
@RestController
public class HiddenTestsAdminController {

    private final HiddenTestsAdminService service;
    private final UserRepository users;

    public HiddenTestsAdminController(HiddenTestsAdminService service, UserRepository users) {
        this.service = service;
        this.users = users;
    }

    @GetMapping("/api/admin/exercises")
    public List<HiddenTestsAdminService.ExerciseItem> list() {
        return service.list();
    }

    @GetMapping("/api/admin/exercises/{courseId}/hidden-tests")
    public HiddenTestsAdminService.HiddenTestsView hiddenTests(@PathVariable String courseId) {
        return service.get(courseId);
    }

    @PutMapping("/api/admin/exercises/{courseId}/hidden-tests")
    public HiddenTestsAdminService.HiddenTestsView save(@AuthenticationPrincipal String userId,
            @PathVariable String courseId,
            @RequestBody(required = false) HiddenTestsAdminService.HiddenTestsRequest request) {
        String admin = users.findById(userId).map(User::getEmail).orElse(userId);
        return service.save(admin, courseId, request);
    }
}
