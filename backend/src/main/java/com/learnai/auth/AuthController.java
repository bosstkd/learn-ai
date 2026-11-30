package com.learnai.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Inscription, connexion, déconnexion. Le JWT circule uniquement dans le cookie HttpOnly de session. */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final SessionService sessionService;
    private final SessionCookies cookies;

    public AuthController(AuthService authService, SessionService sessionService, SessionCookies cookies) {
        this.authService = authService;
        this.sessionService = sessionService;
        this.cookies = cookies;
    }

    @PostMapping("/register")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody RegisterRequest request,
                                                 HttpServletRequest http, HttpServletResponse response) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(open(authService.register(request), http, response));
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request,
                              HttpServletRequest http, HttpServletResponse response) {
        return open(authService.login(request), http, response);
    }

    /** Révoque la session côté serveur et efface le cookie. Toujours 204 (idempotent, sans authentification). */
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest http, HttpServletResponse response) {
        sessionService.revoke(cookies.read(http));
        cookies.clear(http, response);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    public ResponseEntity<AuthResponse.UserView> me(@AuthenticationPrincipal String userId) {
        AuthResponse.UserView user = userId == null ? null : authService.currentUser(userId);
        return user == null
                ? ResponseEntity.status(HttpStatus.UNAUTHORIZED).build()
                : ResponseEntity.ok(user);
    }

    private AuthResponse open(AuthResponse.Authenticated auth, HttpServletRequest http, HttpServletResponse response) {
        cookies.write(http, response, auth.token());
        return auth.body();
    }
}
