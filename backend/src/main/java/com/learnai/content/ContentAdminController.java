package com.learnai.content;

import org.springframework.http.HttpStatus;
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

    public ContentAdminController(ContentAdminService admin) {
        this.admin = admin;
    }

    @GetMapping("/courses")
    public ContentAdmin.Structure structure(@RequestParam(required = false) String roadmapId) {
        return admin.structure(roadmapId);
    }

    @PostMapping("/courses/preview")
    public ContentAdmin.Preview preview(@RequestBody ContentAdmin.PreviewRequest request) {
        return admin.preview(request == null ? null : request.markdown());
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
