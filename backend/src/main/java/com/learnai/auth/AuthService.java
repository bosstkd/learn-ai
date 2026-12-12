package com.learnai.auth;

import com.learnai.error.ErrorCode;
import com.learnai.user.AdminAccounts;
import com.learnai.user.User;
import com.learnai.user.UserRepository;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

    private final AdminAccounts admins;
    private final PendingAccountLimit pendingAccounts;

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final LoginAttemptService loginAttempts;
    private final EmailVerificationService verification;
    private final SessionService sessionService;
    private final PasswordResetService passwordResets;
    private final Clock clock;
    private volatile String dummyHash;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder,
                       JwtService jwtService, LoginAttemptService loginAttempts,
                       EmailVerificationService verification, SessionService sessionService,
                       PasswordResetService passwordResets, Clock clock,
                       AdminAccounts admins) {
        this(userRepository, passwordEncoder, jwtService, loginAttempts, verification, sessionService,
                passwordResets, clock, admins, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder,
                       JwtService jwtService, LoginAttemptService loginAttempts,
                       EmailVerificationService verification, SessionService sessionService,
                       PasswordResetService passwordResets, Clock clock,
                       AdminAccounts admins, PendingAccountLimit pendingAccounts) {
        this.pendingAccounts = pendingAccounts;
        this.admins = admins;
        this.passwordResets = passwordResets;
        this.sessionService = sessionService;
        this.userRepository = userRepository;
        this.verification = verification;
        this.loginAttempts = loginAttempts;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.clock = clock;
    }

    /**
     * Crée le compte, inactif tant que l'email n'est pas confirmé : aucune session n'est ouverte,
     * un lien de vérification est envoyé par email.
     * <p>
     * Email déjà utilisé : même réponse qu'une création (pas d'énumération des comptes, plus de 409) ; le compte
     * existant n'est pas modifié (mot de passe reçu ignoré) et seul son titulaire est prévenu par email
     * ({@link EmailVerificationService#notifyExistingAccount}). Un hachage BCrypt est calculé dans les deux cas
     * pour que le temps de réponse ne trahisse pas l'existence du compte.
     */
    public RegistrationResponse register(RegisterRequest request) {
        return register(request, null);
    }

    /**
     * Story #117 : {@code zone} = fuseau du navigateur (en-tête {@code X-Time-Zone}, {@code null} si absent ou
     * invalide) ; avec {@code request.locale()}, retenu sur un NOUVEAU compte (langue et dates du premier email). Un
     * compte existant n'est jamais modifié.
     */
    public RegistrationResponse register(RegisterRequest request, java.time.ZoneId zone) {
        String email = normalizeEmail(request.email());
        if (pendingAccounts != null) {
            pendingAccounts.check(); // avant toute lecture du compte : même réponse que l'email existe ou non
        }
        if (request.password().getBytes(StandardCharsets.UTF_8).length > PasswordPolicy.MAX_BYTES) {
            throw new InvalidPasswordException(ErrorCode.AUTH_PASSWORD_TOO_LONG);
        }
        String passwordHash = passwordEncoder.encode(request.password());
        User existing = userRepository.findByEmail(email).orElse(null);
        if (existing != null) {
            return alreadyRegistered(existing);
        }
        User saved;
        User created = new User(email, passwordHash, Instant.now(clock));
        created.markPasswordPolicyChecked(PasswordPolicy.VERSION); // règle vérifiée par la validation de la requête
        created.declareInitialPreferences(request.locale(), zone);
        try {
            saved = userRepository.save(created);
        } catch (DuplicateKeyException e) {
            // Inscription concurrente : l'index unique fait foi, le compte gagnant est traité comme existant.
            return alreadyRegistered(userRepository.findByEmail(email).orElseThrow(() -> e));
        }
        boolean sent = verification.start(saved);
        return new RegistrationResponse(saved.getEmail(), true, sent);
    }

    private RegistrationResponse alreadyRegistered(User user) {
        boolean sent = verification.notifyExistingAccount(user);
        return new RegistrationResponse(user.getEmail(), true, sent);
    }

    /** Lien de vérification cliqué : l'email est confirmé et une session est ouverte. */
    public AuthResponse.Authenticated verifyEmail(String token) {
        User user = verification.confirm(token);
        loginAttempts.clearAccount(user.getEmail());
        return toResponse(user);
    }

    /**
     * Vérifie les identifiants et émet un JWT. Toute erreur (email inconnu, mot de passe faux)
     * produit la même exception, et un hash factice est vérifié quand l'email est inconnu
     * pour ne pas révéler son existence par le temps de réponse.
     *
     * <p>Après {@code LOGIN_MAX_ATTEMPTS} échecs consécutifs depuis l'adresse du client, l'email est bloqué
     * pour cette adresse ; au-delà de {@code LOGIN_IP_MAX_FAILURES} échecs, c'est l'adresse qui est bloquée ; au-delà
     * de {@code LOGIN_ACCOUNT_MAX_FAILURES} échecs toutes adresses confondues, le compte est bloqué pour les appareils
     * inconnus. Un appareil de confiance ({@link TrustedDevices}) n'est soumis qu'à son propre compteur
     * ({@link AccountLockedException}, voir {@link LoginAttemptService}) : pendant le blocage, le mot de passe n'est
     * même pas vérifié.
     * Les emails inconnus sont comptés de la même façon (aucune différence observable).
     * Compte dont l'email n'est pas confirmé : {@link EmailNotVerifiedException} (403). Mot de passe correct mais
     * non conforme à la règle actuelle : {@link PasswordChangeRequiredException} (403, voir {@link #changePassword}).
     */
    public AuthResponse.Authenticated login(LoginRequest request, String clientIp) {
        return login(request, LoginClient.fromIp(clientIp));
    }

    /** Connexion depuis ce client (adresse IP et appareil de confiance éventuel, voir {@link LoginAttemptService}). */
    public AuthResponse.Authenticated login(LoginRequest request, LoginClient client) {
        User user = authenticate(request.email(), request.password(), client);
        // Compte créé avec une règle plus faible : pas de session tant que le mot de passe n'est pas changé.
        if (!PasswordPolicy.isCompliant(request.password())) {
            throw new PasswordChangeRequiredException();
        }
        if (user.getPasswordPolicyVersion() < PasswordPolicy.VERSION) {
            // Conformité constatée sur le mot de passe en clair : ses prochaines sessions ne seront plus fermées
            // par une migration de la règle (une seule écriture par compte).
            user.markPasswordPolicyChecked(PasswordPolicy.VERSION);
            userRepository.save(user);
        }
        return toResponse(user);
    }

    /**
     * Change le mot de passe à partir des identifiants actuels (mêmes contrôles que la connexion : blocage,
     * réponse identique si l'email est inconnu), puis ferme toutes les sessions existantes de l'utilisateur et
     * en ouvre une nouvelle. Seule voie de connexion d'un compte dont le mot de passe ne respecte plus
     * {@link PasswordPolicy}.
     *
     * @throws InvalidPasswordException nouveau mot de passe trop long ou identique à l'actuel (400, champ newPassword)
     */
    public AuthResponse.Authenticated changePassword(ChangePasswordRequest request, String clientIp) {
        return changePassword(request, LoginClient.fromIp(clientIp));
    }

    public AuthResponse.Authenticated changePassword(ChangePasswordRequest request, LoginClient client) {
        if (request.newPassword().getBytes(StandardCharsets.UTF_8).length > PasswordPolicy.MAX_BYTES) {
            throw new InvalidPasswordException("newPassword", ErrorCode.AUTH_PASSWORD_TOO_LONG);
        }
        User user = authenticate(request.email(), request.currentPassword(), client);
        if (request.newPassword().equals(request.currentPassword())) {
            throw new InvalidPasswordException("newPassword", ErrorCode.AUTH_PASSWORD_UNCHANGED);
        }
        return replacePassword(user, request.newPassword());
    }

    /**
     * Mot de passe oublié : le lien reçu par email ({@link PasswordResetService}, jeton à usage unique) remplace le
     * mot de passe sans connaître l'actuel. Comme un changement : toutes les sessions sont fermées et une nouvelle
     * est ouverte ; les blocages de connexion du compte sont levés (la boîte mail du titulaire est prouvée).
     *
     * @throws InvalidPasswordResetTokenException lien inconnu, déjà utilisé ou expiré (400)
     * @throws InvalidPasswordException nouveau mot de passe trop long (400, champ newPassword)
     */
    public AuthResponse.Authenticated resetPassword(ResetPasswordRequest request) {
        if (request.newPassword().getBytes(StandardCharsets.UTF_8).length > PasswordPolicy.MAX_BYTES) {
            throw new InvalidPasswordException("newPassword", ErrorCode.AUTH_PASSWORD_TOO_LONG);
        }
        User user = passwordResets.consume(request.token());
        loginAttempts.clearAccount(user.getEmail());
        return replacePassword(user, request.newPassword());
    }

    /** Nouveau mot de passe enregistré, toutes les sessions fermées, nouvelle session ouverte juste après. */
    private AuthResponse.Authenticated replacePassword(User user, String newPassword) {
        user.changePassword(passwordEncoder.encode(newPassword), Instant.now(clock));
        user.markPasswordPolicyChecked(PasswordPolicy.VERSION);
        userRepository.save(user);
        // Les sessions ouvertes avec l'ancien mot de passe sont fermées ; la nouvelle commence juste après.
        Instant revokedBefore = sessionService.revokeAll(user.getId());
        Instant startedAt = revokedBefore.truncatedTo(ChronoUnit.MILLIS).plusMillis(1);
        return new AuthResponse.Authenticated(
                jwtService.issue(user.getId(), user.getEmail(), UUID.randomUUID().toString(), startedAt),
                view(user));
    }

    /**
     * Vérifie les identifiants (voir {@link #login}) : blocage, hash factice si l'email est inconnu, compteur
     * d'échecs, puis email confirmé.
     */
    private User authenticate(String rawEmail, String password, LoginClient client) {
        String email = normalizeEmail(rawEmail);
        loginAttempts.currentLock(email, client).ifPresent(lock -> {
            throw lock;
        });
        User user = null;
        boolean valid = false;
        if (password.getBytes(StandardCharsets.UTF_8).length <= PasswordPolicy.MAX_BYTES) { // sinon jamais valide
            user = userRepository.findByEmail(email).orElse(null);
            String hash = user != null ? user.getPasswordHash() : dummyHash();
            valid = passwordEncoder.matches(password, hash) && user != null;
        }
        if (!valid) {
            loginAttempts.recordFailure(email, client).ifPresent(lock -> {
                throw lock;
            });
            throw new InvalidCredentialsException();
        }
        loginAttempts.recordSuccess(email, client);
        // Vérifié après le mot de passe : seul le titulaire du compte apprend qu'il est en attente.
        if (!user.isEmailVerified()) {
            throw new EmailNotVerifiedException();
        }
        return user;
    }

    private String dummyHash() {
        String hash = dummyHash;
        if (hash == null) {
            hash = passwordEncoder.encode("dummy-password-for-timing-1");
            dummyHash = hash;
        }
        return hash;
    }

    public AuthResponse.UserView currentUser(String userId) {
        return userRepository.findById(userId)
                .map(u -> view(u))
                .orElse(null);
    }

    private AuthResponse.Authenticated toResponse(User user) {
        return new AuthResponse.Authenticated(
                jwtService.issue(user.getId(), user.getEmail(), UUID.randomUUID().toString()),
                view(user));
    }

    private AuthResponse.UserView view(User user) {
        return new AuthResponse.UserView(user.getId(), user.getEmail(), admins.isAdmin(user.getEmail()),
                com.learnai.user.UserLocales.isSupported(user.getLocale()) ? user.getLocale() : null,
                validZone(user.getTimeZone()),
                com.learnai.user.UserThemes.isSupported(user.getTheme()) ? user.getTheme() : null);
    }

    /** Fuseau IANA du compte s'il est valide (story #118), sinon {@code null}. */
    static String validZone(String zone) {
        if (zone == null || zone.isBlank()) return null;
        try {
            return java.time.ZoneId.of(zone).getId();
        } catch (java.time.DateTimeException e) {
            return null;
        }
    }

    static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
