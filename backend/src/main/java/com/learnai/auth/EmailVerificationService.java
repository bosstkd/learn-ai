package com.learnai.auth;

import com.learnai.mail.EmailKind;
import com.learnai.mail.MailQueue;
import com.learnai.mail.OutgoingEmail;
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
 * {@code <APP_PUBLIC_URL>verify-email?token=...}. Seul son SHA-256 est stocké sur le compte ; l'email passe par la
 * file d'envoi ({@link MailQueue}) : aucune requête n'attend le serveur SMTP.
 * <p>
 * Adresse des liens : {@code APP_PUBLIC_URL} absolue (obligatoire si {@code APP_PUBLIC_URL_REQUIRED=true}, valeur de
 * l'image Docker). Un chemin seul n'est accepté qu'hors production : il est alors complété par l'hôte de la requête
 * (en-tête Host, falsifiable).
 */
@Service
public class EmailVerificationService {

    private static final Logger LOG = LoggerFactory.getLogger(EmailVerificationService.class);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository users;
    private final MailQueue mail;
    private final Clock clock;
    private final Duration tokenTtl;
    private final Duration resendCooldown;
    private final String publicUrl;

    public EmailVerificationService(UserRepository users, MailQueue mail, Clock clock,
                                    @Value("${app.verification.token-ttl:P1D}") Duration tokenTtl,
                                    @Value("${app.verification.resend-cooldown:PT1M}") Duration resendCooldown,
                                    @Value("${app.verification.public-url:/}") String publicUrl,
                                    @Value("${app.verification.public-url-required:false}") boolean publicUrlRequired) {
        if (tokenTtl.isNegative() || tokenTtl.isZero() || resendCooldown.isNegative()) {
            throw new IllegalStateException("EMAIL_VERIFICATION_TTL must be positive.");
        }
        if (!isAbsolute(normalizeBase(publicUrl))) {
            if (publicUrlRequired) {
                throw new IllegalStateException("APP_PUBLIC_URL must be an absolute URL (https://your-domain/) "
                        + "when APP_PUBLIC_URL_REQUIRED=true: links in emails must not depend on the Host header.");
            }
            LOG.warn("APP_PUBLIC_URL ({}) is not an absolute URL: email links use the Host header of the request, "
                    + "which a client can forge. Set an absolute APP_PUBLIC_URL in production.", publicUrl);
        }
        this.users = users;
        this.mail = mail;
        this.clock = clock;
        this.tokenTtl = tokenTtl;
        this.resendCooldown = resendCooldown;
        this.publicUrl = normalizeBase(publicUrl);
    }

    /**
     * Génère un nouveau jeton (le précédent devient invalide), l'enregistre et envoie le lien.
     *
     * @return {@code true} si l'email a été mis en file d'envoi (envoyé en arrière-plan, avec nouvelles tentatives)
     */
    public boolean start(User user) {
        Instant now = Instant.now(clock);
        String token = newToken();
        Instant expiresAt = now.plus(tokenTtl);
        user.requireVerification(hash(token), now, expiresAt);
        users.save(user);
        return mail.enqueue(new OutgoingEmail(EmailKind.VERIFICATION, user.getEmail(), link(token), expiresAt));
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

    /**
     * Tentative d'inscription avec l'email d'un compte existant : la réponse de l'API reste celle d'une
     * inscription réussie (aucune énumération possible), seul le titulaire de l'adresse est prévenu.
     * <ul>
     *   <li>compte non vérifié : nouveau lien de vérification (comme {@link #resend}, même délai minimal) ;</li>
     *   <li>compte vérifié : avis « un compte existe déjà » avec le lien de connexion, au plus un par
     *   {@code resendCooldown}.</li>
     * </ul>
     *
     * @return {@code false} seulement si la mise en file a échoué (même sémantique que {@link #start}) ;
     * {@code true} si un email a été mis en file ou si le précédent est trop récent
     */
    public boolean notifyExistingAccount(User user) {
        Instant now = Instant.now(clock);
        if (!user.isEmailVerified()) {
            return recent(user.getVerificationSentAt(), now) || start(user);
        }
        if (recent(user.getAccountNoticeSentAt(), now)) {
            return true;
        }
        user.markAccountNoticeSent(now);
        users.save(user);
        return mail.enqueue(new OutgoingEmail(EmailKind.ACCOUNT_EXISTS, user.getEmail(), baseUrl() + "login",
                now.plus(tokenTtl)));
    }

    private boolean recent(Instant sentAt, Instant now) {
        return sentAt != null && sentAt.plus(resendCooldown).isAfter(now);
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
        User saved = users.save(user);
        mail.cancel(saved.getEmail()); // un lien encore en file d'envoi est désormais inutile
        return saved;
    }

    /**
     * Lien absolu : APP_PUBLIC_URL absolue, ou (hors production, voir la classe) chemin complété par l'origine de la
     * requête en cours. Calculé dans la requête, avant la mise en file.
     */
    String link(String token) {
        return baseUrl() + "verify-email?token=" + token;
    }

    private String baseUrl() {
        String base = isAbsolute(publicUrl)
                ? publicUrl
                : ServletUriComponentsBuilder.fromCurrentServletMapping().replacePath(publicUrl)
                        .replaceQuery(null).build().toUriString();
        if (!base.endsWith("/")) {
            base += "/";
        }
        return base;
    }

    static boolean isAbsolute(String url) {
        return url.startsWith("http://") || url.startsWith("https://");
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
