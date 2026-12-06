package com.learnai.auth;

import com.learnai.user.AdminAccounts;
import com.learnai.user.User;
import com.learnai.user.UserRepository;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Compte de RECETTE (story #109) : la recette de livraison ({@code E2E_STACK=remote scripts/e2e.sh}) se connecte à
 * l'application déployée avec un compte ACTIF ; l'inscription publique exige un email réellement reçu. L'exploitant
 * déclare donc ce compte dans l'environnement du backend :
 * <ul>
 *   <li>{@code ACCEPTANCE_ACCOUNT_EMAIL} (vide = mécanisme inactif, défaut) ;</li>
 *   <li>{@code ACCEPTANCE_ACCOUNT_PASSWORD}, ou {@code ACCEPTANCE_ACCOUNT_PASSWORD_FILE} (fichier lu, espaces finaux
 *   retirés) : obligatoire si l'email est donné, doit respecter {@link PasswordPolicy} (sinon démarrage refusé).</li>
 * </ul>
 * À chaque démarrage ({@link #ensure}) : compte absent => créé ACTIF (email vérifié, marqué
 * {@code acceptanceAccount}) ; compte de recette existant => réactivé, mot de passe remplacé s'il a changé (ses
 * sessions sont alors fermées), blocages de connexion levés ; compte ORDINAIRE au même email => JAMAIS modifié
 * (aucune prise de contrôle du compte d'un apprenant ; ERROR au journal). Un administrateur ({@code ADMIN_EMAILS} ou
 * rôle accordé) ne peut pas servir de compte de recette : démarrage refusé. Le mot de passe n'est jamais journalisé.
 */
@Component
@Order(8)
public class AcceptanceAccount implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AcceptanceAccount.class);

    /** Ce que {@link #ensure} a fait. */
    public enum Outcome {
        /** Aucun compte de recette configuré. */
        DISABLED,
        /** Compte créé, actif. */
        CREATED,
        /** Compte de recette existant : mot de passe remplacé (sessions fermées). */
        PASSWORD_UPDATED,
        /** Compte de recette existant, mot de passe inchangé (réactivé si besoin). */
        UNCHANGED,
        /** Un compte ordinaire porte cet email : laissé tel quel. */
        REFUSED_EXISTING_ACCOUNT
    }

    private final String email;
    private final String password;
    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final SessionService sessions;
    private final LoginAttemptService loginAttempts;
    private final AdminAccounts admins;
    private final Clock clock;
    private boolean expected;

    /** Message d'avertissement (story #111) quand la pile de test attend un compte de recette non déclaré. */
    public static final String MISSING_WARNING = "No acceptance account is declared: the delivery acceptance test "
            + "(E2E_STACK=remote scripts/e2e.sh, scripts/delivery-acceptance.sh) cannot log in. Add "
            + "ACCEPTANCE_ACCOUNT_EMAIL and ACCEPTANCE_ACCOUNT_PASSWORD to the .env file of this environment, then "
            + "restart the backend (docs/06-recette-de-livraison.md).";

    public AcceptanceAccount(@Value("${app.acceptance-account.email:}") String email,
                             @Value("${app.acceptance-account.password:}") String password,
                             @Value("${app.acceptance-account.password-file:}") String passwordFile,
                             UserRepository users, PasswordEncoder encoder, SessionService sessions,
                             LoginAttemptService loginAttempts, AdminAccounts admins, Clock clock) {
        this.email = email == null || email.isBlank() ? null : AuthService.normalizeEmail(email);
        this.password = this.email == null ? null : resolvePassword(password, passwordFile);
        if (this.email != null) {
            check(this.email, this.password);
        }
        this.users = users;
        this.encoder = encoder;
        this.sessions = sessions;
        this.loginAttempts = loginAttempts;
        this.admins = admins;
        this.clock = clock;
    }

    /** Mot de passe donné directement, sinon lu dans le fichier ; {@code null} si aucun des deux. */
    static String resolvePassword(String password, String passwordFile) {
        if (password != null && !password.isEmpty()) {
            return password;
        }
        if (passwordFile == null || passwordFile.isBlank()) {
            return null;
        }
        try {
            return Files.readString(Path.of(passwordFile), StandardCharsets.UTF_8).stripTrailing();
        } catch (IOException e) {
            throw new IllegalStateException("ACCEPTANCE_ACCOUNT_PASSWORD_FILE cannot be read: " + passwordFile, e);
        }
    }

    /** Configuration refusée au démarrage (jamais de compte de recette au mot de passe faible ou absent). */
    static void check(String email, String password) {
        if (!email.matches("[^@\\s]+@[^@\\s]+")) {
            throw new IllegalStateException("ACCEPTANCE_ACCOUNT_EMAIL is not a valid email address.");
        }
        if (password == null || password.isEmpty()) {
            throw new IllegalStateException("ACCEPTANCE_ACCOUNT_EMAIL is set: ACCEPTANCE_ACCOUNT_PASSWORD or "
                    + "ACCEPTANCE_ACCOUNT_PASSWORD_FILE is required.");
        }
        if (!PasswordPolicy.isCompliant(password)) {
            throw new IllegalStateException("ACCEPTANCE_ACCOUNT_PASSWORD does not follow the password rule: "
                    + PasswordPolicy.MESSAGE);
        }
    }

    @Override
    public void run(ApplicationArguments args) {
        Outcome outcome = ensure();
        String missing = missingWarning(expected, outcome);
        if (missing != null) {
            log.warn(missing);
        }
        switch (outcome) {
            case DISABLED -> { }
            case REFUSED_EXISTING_ACCOUNT -> log.error("Acceptance account {}: an ordinary learner account already uses "
                    + "this email; it was NOT modified. Choose another ACCEPTANCE_ACCOUNT_EMAIL.", email);
            default -> log.info("Acceptance account {}: {} (active, for the delivery acceptance test).", email,
                    outcome.name().toLowerCase(java.util.Locale.ROOT).replace('_', ' '));
        }
    }

    /** {@code ACCEPTANCE_ACCOUNT_EXPECTED} (story #111) : la pile attend un compte de recette. */
    @Value("${app.acceptance-account.expected:false}")
    void setExpected(boolean expected) {
        this.expected = expected;
    }

    /** Avertissement à journaliser (pur) : compte attendu mais non déclaré ; null sinon. */
    static String missingWarning(boolean expected, Outcome outcome) {
        return expected && outcome == Outcome.DISABLED ? MISSING_WARNING : null;
    }

    /** Crée ou entretient le compte de recette configuré (idempotent). */
    public Outcome ensure() {
        if (email == null) {
            return Outcome.DISABLED;
        }
        if (admins.isAdmin(email)) {
            throw new IllegalStateException("ACCEPTANCE_ACCOUNT_EMAIL must not be an administrator account.");
        }
        Instant now = Instant.now(clock);
        User existing = users.findByEmail(email).orElse(null);
        if (existing == null) {
            User created = new User(email, encoder.encode(password), now);
            created.markPasswordPolicyChecked(PasswordPolicy.VERSION);
            created.markAcceptanceAccount(now);
            try {
                users.save(created);
            } catch (DuplicateKeyException e) {
                return ensure(); // créé en même temps par une autre instance : traité comme existant
            }
            loginAttempts.clearAccount(email);
            return Outcome.CREATED;
        }
        if (!existing.isAcceptanceAccount()) {
            return Outcome.REFUSED_EXISTING_ACCOUNT;
        }
        Outcome outcome = Outcome.UNCHANGED;
        if (!encoder.matches(password, existing.getPasswordHash())) {
            existing.changePassword(encoder.encode(password), now);
            outcome = Outcome.PASSWORD_UPDATED;
        }
        existing.markPasswordPolicyChecked(PasswordPolicy.VERSION);
        existing.markAcceptanceAccount(now);
        users.save(existing);
        if (outcome == Outcome.PASSWORD_UPDATED) {
            sessions.revokeAll(existing.getId());
        }
        loginAttempts.clearAccount(email);
        return outcome;
    }

    /** Email du compte de recette configuré ({@code null} = inactif). */
    public String email() {
        return email;
    }
}
