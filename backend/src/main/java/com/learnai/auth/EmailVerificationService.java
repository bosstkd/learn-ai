package com.learnai.auth;

import com.learnai.mail.MailDeliveryException;
import com.learnai.mail.VerificationMailer;
import com.learnai.user.User;
import com.learnai.user.UserRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/**
 * Vérification de l'adresse email : à l'inscription, un jeton aléatoire (256 bits, usage unique,
 * valable {@code EMAIL_VERIFICATION_TTL}) est envoyé par email sous forme de lien
 * {@code <APP_PUBLIC_URL>verify-email?token=...}. Seul son SHA-256 est stocké.
 */
@Service
public class EmailVerificationService {

    private static final Logger LOG = LoggerFactory.getLogger(EmailVerificationService.class);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository users;
    private final VerificationMailer mailer;
    private final Clock clock;
    private final Duration tokenTtl;
    private final Duration resendCooldown;
    private final String publicUrl;

    public EmailVerificationService(UserRepository users, VerificationMailer mailer, Clock clock,
                                    @Value("${app.verification.token-ttl:P1D}") Duration tokenTtl,
                                    @Value("${app.verification.resend-cooldown:PT1M}") Duration resendCooldown,
                                    @Value("${app.verification.public-url:/}") String publicUrl) {
        if (tokenTtl.isNegative() || tokenTtl.isZero() || resendCooldown.isNegative()) {
            throw new IllegalStateException("EMAIL_VERIFICATION_TTL must be positive.");
        }
        this.users = users;
        this.mailer = mailer;
        this.clock = clock;
        this.tokenTtl = tokenTtl;
        this.resendCooldown = resendCooldown;
        this.publicUrl = normalizeBase(publicUrl);
    }

    /**
     * Génère un nouveau jeton (le précédent devient invalide), l'enregistre et envoie le lien.
     *
     * @return {@code true} si l'email a été remis au serveur SMTP
     */
    public boolean start(User user) {
        Instant now = Instant.now(clock);
        String token = newToken();
        user.requireVerification(hash(token), now, now.plus(tokenTtl));
        users.save(user);
        try {
            mailer.sendVerification(user.getEmail(), link(token));
            return true;
        } catch (MailDeliveryException e) {
            LOG.error("Verification email could not be sent to user {}", user.getId(), e);
            return false;
        }
    }

    /**
     * Renvoie un lien si l'email correspond à un compte non vérifié et que le dernier envoi date de plus
     * de {@code resendCooldown}. Silencieux sinon (aucune information sur l'existence du compte).
     */
    public void resend(String email) {
        Instant now = Instant.now(clock);
        users.findByEmail(AuthService.normalizeEmail(email))
                .filter(u -> !u.isEmailVerified())
                .filter(u -> u.getVerificationSentAt() == null
                        || !u.getVerificationSentAt().plus(resendCooldown).isAfter(now))
                .ifPresent(this::start);
    }

    /** Consomme le jeton : l'email est vérifié. Jeton inconnu, déjà utilisé ou expiré => exception. */
    public User confirm(String token) {
        Instant now = Instant.now(clock);
        User user = Optional.ofNullable(token)
                .filter(t -> !t.isBlank() && t.length() <= 128)
                .flatMap(t -> users.findByVerificationTokenHash(hash(t)))
                .filter(u -> u.getVerificationExpiresAt() != null && u.getVerificationExpiresAt().isAfter(now))
                .orElseThrow(InvalidVerificationTokenException::new);
        user.markEmailVerified(now);
        return users.save(user);
    }

    /** Lien absolu : APP_PUBLIC_URL absolue, ou chemin complété par l'origine de la requête en cours. */
    String link(String token) {
        String base = publicUrl.startsWith("http://") || publicUrl.startsWith("https://")
                ? publicUrl
                : ServletUriComponentsBuilder.fromCurrentServletMapping().replacePath(publicUrl)
                        .replaceQuery(null).build().toUriString();
        if (!base.endsWith("/")) {
            base += "/";
        }
        return base + "verify-email?token=" + token;
    }

    static String normalizeBase(String url) {
        String base = url == null || url.isBlank() ? "/" : url.trim();
        return base.endsWith("/") ? base : base + "/";
    }

    static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
