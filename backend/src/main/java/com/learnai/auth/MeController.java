package com.learnai.auth;

import com.learnai.user.UserLocales;
import jakarta.validation.Valid;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Compte connecté (story #116) : {@code GET /api/me} = {id, email, admin, locale} (comme {@code GET /api/auth/me}) ;
 * {@code PATCH /api/me/locale {locale}} enregistre la langue de l'interface ({@code fr}|{@code en}, sinon 400
 * {@code Invalid request data.} errors{locale}) => {locale}. Session (cookie) et jeton CSRF exigés ; compte supprimé
 * entre-temps => 401.
 */
@RestController
@RequestMapping("/api/me")
public class MeController {

    private final AuthService authService;
    private final UserLocales locales;

    public MeController(AuthService authService, UserLocales locales) {
        this.authService = authService;
        this.locales = locales;
    }

    @GetMapping
    public ResponseEntity<AuthResponse.UserView> me(@AuthenticationPrincipal String userId) {
        AuthResponse.UserView user = userId == null ? null : authService.currentUser(userId);
        return user == null ? ResponseEntity.status(HttpStatus.UNAUTHORIZED).build() : ResponseEntity.ok(user);
    }

    @PatchMapping("/locale")
    public ResponseEntity<Map<String, String>> updateLocale(@AuthenticationPrincipal String userId,
                                                            @Valid @RequestBody LocaleRequest request) {
        if (userId == null || !locales.update(userId, request.locale())) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        return ResponseEntity.ok(Map.of("locale", request.locale()));
    }
}
