package com.learnai.user;

import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Gestion EN LIGNE des administrateurs (story #103, rôle ADMIN exigé) : liste, rôle accordé à un compte existant,
 * rôle retiré (jamais à un propriétaire {@code ADMIN_EMAILS}, ni à soi-même). Voir {@link AdminAccounts}.
 */
@RestController
@RequestMapping("/api/admin/admins")
public class AdminRolesController {

    /** Corps de {@code POST} : email du compte qui devient administrateur. */
    public record GrantRequest(String email) {
    }

    private final AdminAccounts admins;
    private final UserRepository users;

    public AdminRolesController(AdminAccounts admins, UserRepository users) {
        this.admins = admins;
        this.users = users;
    }

    @GetMapping
    public List<AdminAccounts.Admin> list() {
        return admins.list();
    }

    @PostMapping
    public AdminAccounts.Admin grant(@AuthenticationPrincipal String userId, @RequestBody GrantRequest request) {
        return admins.grant(request == null ? null : request.email(), emailOf(userId));
    }

    @DeleteMapping("/{email}")
    public ResponseEntity<Void> revoke(@AuthenticationPrincipal String userId, @PathVariable String email) {
        admins.revoke(email, emailOf(userId));
        return ResponseEntity.noContent().build();
    }

    private String emailOf(String userId) {
        return users.findById(userId).map(User::getEmail).orElse(userId);
    }
}
