package com.learnai.content;

import com.learnai.user.User;
import com.learnai.user.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Story #30 : administration des cours et des étapes ({@link ContentAdminService}) ; rôle ADMIN exigé
 * ({@code /api/admin/**} dans {@code SecurityConfig} : 401 sans session, 403 sinon).
 */
@RestController
@RequestMapping("/api/admin")
public class ContentAdminController {

    private final ContentAdminService admin;
    private final UserRepository users;

    public ContentAdminController(ContentAdminService admin, UserRepository users) {
        this.admin = admin;
        this.users = users;
    }

    @GetMapping("/courses")
    public ContentAdmin.Structure structure(@RequestParam(required = false) String roadmapId) {
        return admin.structure(roadmapId);
    }

    @PostMapping("/courses/preview")
    public ContentAdmin.Preview preview(@RequestBody ContentAdmin.PreviewRequest request) {
        return request == null ? admin.preview(null, null) : admin.preview(request.courseId(), request.markdown());
    }

    @GetMapping("/courses/{courseId}")
    public ContentAdmin.CourseDetail course(@PathVariable String courseId) {
        return admin.course(courseId);
    }

    @PostMapping("/courses")
    public ResponseEntity<ContentAdmin.CourseDetail> create(@RequestBody ContentAdmin.CourseRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(admin.create(request));
    }

    @PutMapping("/courses/{courseId}")
    public ContentAdmin.CourseDetail update(@PathVariable String courseId,
                                            @RequestBody ContentAdmin.CourseRequest request) {
        return admin.update(courseId, request);
    }

    @PostMapping("/courses/{courseId}/publish")
    public ContentAdmin.CourseDetail publish(@PathVariable String courseId) {
        return admin.publish(courseId);
    }

    @PostMapping("/courses/{courseId}/unpublish")
    public ContentAdmin.CourseDetail unpublish(@PathVariable String courseId) {
        return admin.unpublish(courseId);
    }

    @DeleteMapping("/courses/{courseId}")
    public ResponseEntity<Void> delete(@PathVariable String courseId) {
        admin.delete(courseId);
        return ResponseEntity.noContent().build();
    }

    /** Story #114 : rend le cours à ses fichiers livrés (409 si créé en ligne ou absent des fichiers). */
    @PostMapping("/courses/{courseId}/revert")
    public ContentAdmin.CourseDetail revert(@PathVariable String courseId) {
        return admin.revert(courseId);
    }

    /** Story #114 : relecture humaine de la version actuelle d'un cours géré en ligne. */
    @PostMapping("/courses/{courseId}/review")
    public ContentAdmin.CourseDetail review(@AuthenticationPrincipal String userId, @PathVariable String courseId,
                                            @RequestBody ContentAdmin.ReviewRequest request) {
        return admin.review(courseId, request, users.findById(userId).map(User::getEmail).orElse(userId));
    }

    /** Story #114 : export pour le contrôle rédactionnel ({@code scripts/online-content-check.py}). */
    @GetMapping("/courses/{courseId}/export")
    public ContentAdmin.Export export(@PathVariable String courseId) {
        return admin.export(courseId);
    }

    /** Story #114 : rend l'étape à son fichier livré. */
    @PostMapping("/steps/{stepId}/revert")
    public ContentAdmin.StepItem revertStep(@PathVariable String stepId) {
        return admin.revertStep(stepId);
    }

    /** Story #153 : publie le module (409 sans cours publié). */
    @PostMapping("/steps/{stepId}/publish")
    public ContentAdmin.StepItem publishStep(@PathVariable String stepId) {
        return admin.publishStep(stepId);
    }

    /** Story #153 : retire le module (masqué des apprenants avec ses cours). */
    @PostMapping("/steps/{stepId}/unpublish")
    public ContentAdmin.StepItem unpublishStep(@PathVariable String stepId) {
        return admin.unpublishStep(stepId);
    }

    @PostMapping("/steps")
    public ResponseEntity<ContentAdmin.StepItem> createStep(@RequestBody ContentAdmin.StepRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(admin.createStep(request));
    }

    @PutMapping("/steps/{stepId}")
    public ContentAdmin.StepItem updateStep(@PathVariable String stepId,
                                            @RequestBody ContentAdmin.StepRequest request) {
        return admin.updateStep(stepId, request);
    }

    @DeleteMapping("/steps/{stepId}")
    public ResponseEntity<Void> deleteStep(@PathVariable String stepId) {
        admin.deleteStep(stepId);
        return ResponseEntity.noContent().build();
    }
}
