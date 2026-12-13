package com.learnai.auth;

import com.learnai.mail.EmailKind;
import com.learnai.mail.MailQueue;
import com.learnai.user.LearnerTimeZones;
import com.learnai.user.User;
import com.learnai.user.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

/**
 * Mot de passe oublié : un lien {@code <APP_PUBLIC_URL>reset-password?token=...} (jeton aléatoire 256 bits, usage
 * unique, valable {@code PASSWORD_RESET_TTL}) est envoyé par la file d'emails au titulaire d'un compte vérifié.
 * Seul le SHA-256 du jeton est stocké ({@code User.passwordResetTokenHash}). Aucune réponse ne révèle l'existence
 * du compte : la demande répond toujours de la même façon ; un compte dont l'email n'est pas confirmé reçoit à la
 * place un nouveau lien de vérification (même délai minimal). Le jeton est consommé atomiquement
 * ({@code findAndModify}) : deux utilisations simultanées du même lien ne peuvent pas réussir toutes les deux.
 */
@Service
public class PasswordResetService {

    private final UserRepository users;
    private final MongoTemplate mongo;
    private final MailQueue mail;
    private final EmailVerificationService verification;
    private final Clock clock;
    private final Duration tokenTtl;
    private final Duration cooldown;
    private LearnerTimeZones timeZones;

    /** Story #117 : fuseau des dates écrites dans les emails (absent = UTC). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setTimeZones(LearnerTimeZones timeZones) {
        this.timeZones = timeZones;
    }

    public PasswordResetService(UserRepository users, MongoTemplate mongo, MailQueue mail,
                                EmailVerificationService verification, Clock clock,
                                @Value("${app.password-reset.token-ttl:PT1H}") Duration tokenTtl,
                                @Value("${app.verification.resend-cooldown:PT1M}") Duration cooldown) {
        if (tokenTtl.isNegative() || tokenTtl.isZero()) {
            throw new IllegalStateException("PASSWORD_RESET_TTL must be positive.");
        }
        this.users = users;
        this.mongo = mongo;
        this.mail = mail;
        this.verification = verification;
        this.clock = clock;
        this.tokenTtl = tokenTtl;
        this.cooldown = cooldown;
    }

    /**
     * Demande de réinitialisation : silencieuse (aucune information sur l'existence du compte). Compte vérifié =>
     * nouveau lien (le précédent devient invalide), au plus un par délai minimal ; compte non vérifié => nouveau
     * lien de vérification ({@link EmailVerificationService#resend}).
     */
    public void request(String email) {
        Instant now = clock.instant();
        Optional<User> found = users.findByEmail(AuthService.normalizeEmail(email));
        if (found.isEmpty()) {
            return;
        }
        User user = found.get();
        if (!user.isEmailVerified()) {
            verification.resend(user.getEmail());
            return;
        }
        if (user.getPasswordResetSentAt() != null && user.getPasswordResetSentAt().plus(cooldown).isAfter(now)) {
            return;
        }
        String token = EmailVerificationService.newToken();
        Instant expiresAt = now.plus(tokenTtl);
        user.requirePasswordReset(EmailVerificationService.hash(token), now, expiresAt);
        users.save(user);
        mail.enqueue(AccountEmails.of(EmailKind.PASSWORD_RESET, user, link(token, user.getLocale()), expiresAt, timeZones));
    }

    /**
     * Consomme le jeton (usage unique, atomique) et renvoie le compte. Jeton inconnu, déjà utilisé ou expiré =>
     * {@link InvalidPasswordResetTokenException}.
     */
    public User consume(String token) {
        Instant now = clock.instant();
        if (token == null || token.isBlank() || token.length() > 128) {
            throw new InvalidPasswordResetTokenException();
        }
        User user = mongo.findAndModify(
                Query.query(Criteria.where("passwordResetTokenHash").is(EmailVerificationService.hash(token))
                        .and("passwordResetExpiresAt").gt(now)),
                new Update().unset("passwordResetTokenHash").unset("passwordResetExpiresAt"),
                FindAndModifyOptions.options().returnNew(true), User.class);
        if (user == null) {
            throw new InvalidPasswordResetTokenException();
        }
        return user;
    }

    /** Lien absolu fondé sur l'adresse publique ({@link PublicAddress}, jamais sur la requête en cours). */
    String link(String token) {
        return link(token, null);
    }

    /** Story #132 : lien portant la langue du compte ({@link com.learnai.mail.EmailLinks}). */
    String link(String token, String accountLocale) {
        return com.learnai.mail.EmailLinks.of(verification.baseUrl(), "reset-password",
                java.util.Map.of("token", token), accountLocale);
    }
}
