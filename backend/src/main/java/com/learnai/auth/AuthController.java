package com.learnai.auth;

import com.learnai.error.ApiMessage;
import com.learnai.error.SuccessCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Inscription (avec vérification d'email), connexion, déconnexion. Le JWT circule uniquement dans le cookie HttpOnly de session. */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final SessionService sessionService;
    private final SessionCookies cookies;
    private final EmailVerificationService verification;
    private final RegistrationRateLimiter registrationLimiter;
    private final RegistrationChallengeService registrationChallenges;
    private final SessionBoundCsrfTokens csrfTokens;
    private final TrustedDevices trustedDevices;
    private final ClientAddresses clientAddresses;
    private final PasswordResetService passwordResets;

    public AuthController(AuthService authService, SessionService sessionService, SessionCookies cookies,
                          EmailVerificationService verification, RegistrationRateLimiter registrationLimiter,
                          RegistrationChallengeService registrationChallenges, SessionBoundCsrfTokens csrfTokens,
                          TrustedDevices trustedDevices, ClientAddresses clientAddresses,
                          PasswordResetService passwordResets) {
        this.passwordResets = passwordResets;
        this.clientAddresses = clientAddresses;
        this.csrfTokens = csrfTokens;
        this.trustedDevices = trustedDevices;
        this.registrationChallenges = registrationChallenges;
        this.verification = verification;
        this.registrationLimiter = registrationLimiter;
        this.authService = authService;
        this.sessionService = sessionService;
        this.cookies = cookies;
    }

    /** Défi de preuve de travail à résoudre avant l'inscription (public, sans état). */
    @GetMapping("/register-challenge")
    public RegistrationChallengeResponse registerChallenge(HttpServletRequest http) {
        return registrationChallenges.issue(clientAddresses.of(http));
    }

    /**
     * 429 au-delà de REGISTER_MAX_ATTEMPTS tentatives (inscriptions et renvois de lien) par IP et par REGISTER_RATE_WINDOW (comptée avant la
     * preuve) ; 400 si la preuve de travail ({@code proof}) est absente, invalide, expirée ou rejouée.
     */
    @PostMapping("/register")
    public ResponseEntity<RegistrationResponse> register(@Valid @RequestBody RegisterRequest request,
                                                         HttpServletRequest http) {
        ClientAddress address = clientAddresses.of(http);
        registrationLimiter.acquire(address);
        registrationChallenges.verify(request.proof(), address);
        // Fuseau du navigateur : facultatif, un en-tête invalide est ignoré (l'inscription n'échoue pas pour lui).
        java.time.ZoneId zone = parseZone(http.getHeader(com.learnai.user.LearnerTimeZones.HEADER));
        return ResponseEntity.status(HttpStatus.CREATED).body(authService.register(request, zone));
    }

    private static java.time.ZoneId parseZone(String header) {
        try {
            return com.learnai.user.LearnerTimeZones.parse(header).orElse(null);
        } catch (com.learnai.user.InvalidTimeZoneException e) {
            return null;
        }
    }

    /** Confirme l'email (jeton du lien reçu) et ouvre la session. 400 si le lien est invalide/expiré. */
    @PostMapping("/verify-email")
    public AuthResponse verifyEmail(@Valid @RequestBody VerifyEmailRequest request,
                                    HttpServletRequest http, HttpServletResponse response) {
        return open(authService.verifyEmail(request.token()), http, response);
    }

    /**
     * Renvoie un lien si le compte existe et n'est pas vérifié : 202 (pas d'énumération). Compte dans la même limite
     * par adresse IP que l'inscription (les deux déclenchent des emails) : 429 au-delà, que le compte existe ou non.
     */
    @PostMapping("/resend-verification")
    public ResponseEntity<ApiMessage> resendVerification(@Valid @RequestBody ResendVerificationRequest request,
                                                         HttpServletRequest http) {
        registrationLimiter.acquire(clientAddresses.of(http));
        verification.resend(request.email());
        return ResponseEntity.accepted().body(ApiMessage.of(SuccessCode.AUTH_VERIFICATION_RESENT));
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request,
                              HttpServletRequest http, HttpServletResponse response) {
        return open(authService.login(request, client(http, request.email())), http, response);
    }

    /**
     * Change le mot de passe (public : identifiants actuels requis, comme la connexion) ; ferme les autres
     * sessions et ouvre une nouvelle session. Obligatoire pour un compte dont le mot de passe ne respecte plus la
     * règle (403 au login). 400 (errors.newPassword), 401, 403 email non confirmé, 429 comme le login.
     */
    @PostMapping("/change-password")
    public AuthResponse changePassword(@Valid @RequestBody ChangePasswordRequest request,
                                       HttpServletRequest http, HttpServletResponse response) {
        return open(authService.changePassword(request, client(http, request.email())), http, response);
    }

    /**
     * Mot de passe oublié : envoie un lien de réinitialisation si le compte existe (vérifié), sinon rien ; toujours
     * 202 (pas d'énumération). Compte dans la même limite par adresse IP que l'inscription et le renvoi de lien.
     */
    @PostMapping("/forgot-password")
    public ResponseEntity<ApiMessage> forgotPassword(@Valid @RequestBody ForgotPasswordRequest request,
                                                     HttpServletRequest http) {
        registrationLimiter.acquire(clientAddresses.of(http));
        passwordResets.request(request.email());
        return ResponseEntity.accepted().body(ApiMessage.of(SuccessCode.AUTH_PASSWORD_RESET_REQUESTED));
    }

    /**
     * Nouveau mot de passe depuis le lien reçu : ferme toutes les sessions et en ouvre une nouvelle (même corps que
     * la connexion). 400 si le lien est invalide/expiré/déjà utilisé ou si le mot de passe ne respecte pas la règle.
     */
    @PostMapping("/reset-password")
    public AuthResponse resetPassword(@Valid @RequestBody ResetPasswordRequest request,
                                      HttpServletRequest http, HttpServletResponse response) {
        return open(authService.resetPassword(request), http, response);
    }

    /** Révoque la session côté serveur et efface le cookie. Toujours 204 (idempotent, sans authentification). */
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest http, HttpServletResponse response) {
        sessionService.revoke(cookies.read(http));
        cookies.clear(http, response);
        // Story #122 : jeton CSRF anonyme posé avec la fin de session ; sinon le cookie restait lié à la session
        // fermée et la connexion suivante était refusée une fois (403 X-CSRF-Rejected) puis rejouée.
        csrfTokens.rotate(null, http, response);
        return ResponseEntity.noContent().build();
    }

    /**
     * Déconnexion de tous les appareils (authentifié) : toutes les sessions de l'utilisateur ouvertes jusqu'ici,
     * y compris un jeton volé, sont refusées ; le cookie courant est effacé. 204.
     */
    @PostMapping("/logout-all")
    public ResponseEntity<Void> logoutAll(@AuthenticationPrincipal String userId, HttpServletRequest http,
                                          HttpServletResponse response) {
        sessionService.revokeAll(userId);
        cookies.clear(http, response);
        csrfTokens.rotate(null, http, response);
        return ResponseEntity.noContent().build();
    }

    /**
     * Jeton CSRF (public) : aussi posé dans le cookie lisible {@code XSRF-TOKEN} ; à recopier dans l'en-tête
     * {@code X-XSRF-TOKEN} de toute requête qui modifie l'état. Le front l'appelle quand le cookie est absent.
     */
    @GetMapping("/csrf")
    public CsrfTokenResponse csrf(CsrfToken token) {
        return new CsrfTokenResponse(token.getHeaderName(), token.getToken());
    }

    @GetMapping("/me")
    public ResponseEntity<AuthResponse.UserView> me(@AuthenticationPrincipal String userId) {
        AuthResponse.UserView user = userId == null ? null : authService.currentUser(userId);
        return user == null
                ? ResponseEntity.status(HttpStatus.UNAUTHORIZED).build()
                : ResponseEntity.ok(user);
    }

    /**
     * Client d'une tentative de connexion : adresse (IP, ou IP + navigateur derrière une adresse partagée :
     * {@link ClientAddress#addressKey()}) et appareil de confiance reconnu pour cet email.
     */
    private LoginClient client(HttpServletRequest http, String email) {
        ClientAddress address = clientAddresses.of(http);
        return new LoginClient(address.addressKey(),
                trustedDevices.recognise(http, AuthService.normalizeEmail(email)).orElse(null), address.shared());
    }

    /**
     * Session ouverte : cookie de session, jeton CSRF lié à la nouvelle session, et appareil de confiance pour ce
     * compte (cookie {@link TrustedDevices#COOKIE_NAME}, voir {@link LoginAttemptService}).
     */
    private AuthResponse open(AuthResponse.Authenticated auth, HttpServletRequest http, HttpServletResponse response) {
        cookies.write(http, response, auth.token());
        csrfTokens.rotate(auth.token().sessionId(), http, response);
        trustedDevices.remember(auth.user().email(), http, response);
        return auth.body();
    }
}
