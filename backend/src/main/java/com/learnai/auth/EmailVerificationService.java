package com.learnai.auth;

import com.learnai.mail.EmailKind;
import com.learnai.mail.MailQueue;
import com.learnai.user.LearnerTimeZones;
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
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Vérification de l'adresse email : à l'inscription, un jeton aléatoire (256 bits, usage unique,
 * valable {@code EMAIL_VERIFICATION_TTL}) est envoyé par email sous forme de lien
 * {@code <APP_PUBLIC_URL>verify-email?token=...}. Seul son SHA-256 est stocké sur le compte ; l'email passe par la
 * file d'envoi ({@link MailQueue}) : aucune requête n'attend le serveur SMTP.
 * <p>
 * Adresse des liens : {@link PublicAddress} ({@code APP_PUBLIC_URL}, URL absolue obligatoire, démarrage refusé
 * sinon ; remplaçable en ligne par un administrateur) : le lien ne dépend jamais de la requête (en-tête Host).
 */
@Service
public class EmailVerificationService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository users;
    private final MailQueue mail;
    private final Clock clock;
    private final Duration tokenTtl;
    private final Duration resendCooldown;
    private final PublicAddress publicAddress;
    private LearnerTimeZones timeZones;

    /** Adresse des liens fixe (tests unitaires) ; refusée si elle n'est pas absolue. */
    public EmailVerificationService(UserRepository users, MailQueue mail, Clock clock, Duration tokenTtl,
                                    Duration resendCooldown, String publicUrl) {
        this(users, mail, clock, tokenTtl, resendCooldown, PublicAddress.fixed(publicUrl));
    }

    @org.springframework.beans.factory.annotation.Autowired
    public EmailVerificationService(UserRepository users, MailQueue mail, Clock clock,
                                    @Value("${app.verification.token-ttl:P1D}") Duration tokenTtl,
                                    @Value("${app.verification.resend-cooldown:PT1M}") Duration resendCooldown,
                                    PublicAddress publicAddress) {
        if (tokenTtl.isNegative() || tokenTtl.isZero() || resendCooldown.isNegative()) {
            throw new IllegalStateException("EMAIL_VERIFICATION_TTL must be positive.");
        }
        this.users = users;
        this.mail = mail;
        this.clock = clock;
        this.tokenTtl = tokenTtl;
        this.resendCooldown = resendCooldown;
        this.publicAddress = publicAddress;
    }

    /** Story #117 : fuseau des dates écrites dans les emails (absent = UTC). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setTimeZones(LearnerTimeZones timeZones) {
        this.timeZones = timeZones;
    }

    /** Hôte de boucle locale ({@code localhost}, {@code 127.x}, {@code [::1]}) : lien inutilisable ailleurs. */
    static boolean isLocalOnly(String url) {
        return PublicAddress.isLocalOnly(url);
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
        return mail.enqueue(AccountEmails.of(EmailKind.VERIFICATION, user, link(token, user.getLocale()), expiresAt, timeZones));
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
     *   <li>compte vérifié : avis « un compte existe déjà » avec les liens de connexion et « mot de passe
     *   oublié » (lien porté = APP_PUBLIC_URL, voir {@code mail.AccountExistsEmail}), au plus un par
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
        // Story #140 : le lien porté (accueil) a la langue du compte ; le texte en dérive connexion et mot de passe
        // oublié, chacun avec la même langue (EmailTemplates.accountExists).
        String home = com.learnai.mail.EmailLinks.of(baseUrl(), "", java.util.Map.of(), user.getLocale());
        return mail.enqueue(AccountEmails.of(EmailKind.ACCOUNT_EXISTS, user, home, now.plus(tokenTtl),
                timeZones));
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

    /** Lien absolu fondé sur APP_PUBLIC_URL (jamais sur la requête en cours). */
    String link(String token) {
        return link(token, null);
    }

    /** Story #132 : lien portant la langue du compte ({@link com.learnai.mail.EmailLinks}). */
    String link(String token, String accountLocale) {
        return com.learnai.mail.EmailLinks.of(baseUrl(), "verify-email", java.util.Map.of("token", token),
                accountLocale);
    }

    /** Adresse publique actuelle ({@link PublicAddress} : réglage administrateur, sinon APP_PUBLIC_URL). */
    String baseUrl() {
        return publicAddress.current();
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
