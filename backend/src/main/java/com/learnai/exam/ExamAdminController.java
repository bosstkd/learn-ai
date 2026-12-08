package com.learnai.exam;

import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Administration de la banque d'examen (story #102) : rôle ADMIN exigé ({@code SecurityConfig}, {@code ADMIN_EMAILS}),
 * sinon 403 (401 sans session). Voir {@link ExamAdminService}.
 */
@RestController
@RequestMapping("/api/admin/exams")
public class ExamAdminController {

    private final ExamAdminService admin;
    private final ExamBankAdmin banks;

    public ExamAdminController(ExamAdminService admin, ExamBankAdmin banks) {
        this.admin = admin;
        this.banks = banks;
    }

    /** Story #30 : examen entier d'un cours (publié ou non), au format des fichiers. */
    @GetMapping("/courses/{courseId}")
    public ExamBankAdmin.BankView bank(@PathVariable String courseId) {
        return banks.view(courseId);
    }

    /** Story #30 : crée ou remplace l'examen entier du cours (validé, journalisé). */
    @PutMapping("/courses/{courseId}")
    public ExamBankAdmin.BankView replaceBank(@PathVariable String courseId,
                                              @RequestBody ExamAdminRequests.BankUpdate update) {
        return banks.replace(courseId, update);
    }

    /** Story #30 : supprime l'examen d'un cours NON publié (409 sinon). */
    @DeleteMapping("/courses/{courseId}")
    public ResponseEntity<Void> deleteBank(@PathVariable String courseId) {
        banks.delete(courseId);
        return ResponseEntity.noContent().build();
    }

    /** Modifications faites en base, au format de {@code /actuator/examedits} (entrée de {@code adopt}). */
    @GetMapping("/edits")
    public ExamEditsEndpoint.Report edits() {
        return admin.edits();
    }

    @GetMapping("/conflicts")
    public List<ExamAdminService.ConflictView> conflicts() {
        return admin.conflicts();
    }

    @PostMapping("/conflicts/{courseId}/{questionId}")
    public ExamAdminService.QuestionDetail resolve(@PathVariable String courseId, @PathVariable String questionId,
                                                   @RequestBody ExamAdminRequests.ConflictResolution resolution) {
        return admin.resolve(courseId, questionId, resolution.keepDatabase());
    }

    @DeleteMapping("/conflicts/{courseId}/{questionId}")
    public ResponseEntity<Void> dismiss(@PathVariable String courseId, @PathVariable String questionId) {
        admin.dismiss(courseId, questionId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/questions/{courseId}/{questionId}")
    public ExamAdminService.QuestionDetail question(@PathVariable String courseId, @PathVariable String questionId) {
        return admin.question(courseId, questionId);
    }

    @PutMapping("/questions/{courseId}/{questionId}")
    public ExamAdminService.QuestionDetail update(@PathVariable String courseId, @PathVariable String questionId,
                                                  @RequestBody ExamAdminRequests.QuestionUpdate update) {
        return admin.update(courseId, questionId, update);
    }
}
