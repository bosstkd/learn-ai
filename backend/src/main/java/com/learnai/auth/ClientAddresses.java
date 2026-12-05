package com.learnai.auth;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Lit l'adresse cliente d'une requête ({@link ClientAddress}). L'en-tête {@link #SHARED_HEADER} (adresse partagée
 * par tous les visiteurs) n'est cru que si {@code TRUST_SHARED_ADDRESS_HEADER=true} ET s'il porte le SECRET partagé
 * avec Nginx ({@code SHARED_ADDRESS_SECRET}, ou fichier {@code SHARED_ADDRESS_SECRET_FILE} généré au premier
 * démarrage sur un volume monté aussi, en lecture seule, par le conteneur web) : un client qui joint le backend
 * sans passer par ce Nginx ne peut pas le forger (il ne connaît pas le secret ; comparaison à temps constant).
 * {@code TRUST_SHARED_ADDRESS_HEADER=true} sans secret => démarrage refusé. Sur une adresse partagée, le cookie
 * visiteur ({@link VisitorCookies}) distingue les navigateurs. Une adresse partagée est signalée dans le journal
 * (au plus une fois par heure) : le proxy amont devrait transmettre X-Forwarded-For.
 */
@Component
public class ClientAddresses {

    /** Posé par Nginx : secret partagé = requête d'un proxy de confiance sans X-Forwarded-For. */
    public static final String SHARED_HEADER = "X-LearnAI-Shared-Address";
    static final Duration WARNING_INTERVAL = Duration.ofHours(1);
    /** Secret utilisable tel quel dans la configuration Nginx (base64url, >= 32 caractères). */
    static final Pattern SECRET = Pattern.compile("[A-Za-z0-9_-]{32,256}");

    private static final Logger LOG = LoggerFactory.getLogger(ClientAddresses.class);

    private final byte[] secret;
    private final VisitorCookies visitors;
    private final Clock clock;
    private final AtomicReference<Instant> lastWarning = new AtomicReference<>(Instant.MIN);

    /** En-tête jamais cru (tests unitaires). */
    public ClientAddresses(VisitorCookies visitors, Clock clock) {
        this(null, visitors, clock);
    }

    @Autowired
    public ClientAddresses(@Value("${app.client.trust-shared-address-header:false}") boolean trustHeader,
                           @Value("${app.client.shared-address-secret:}") String secret,
                           @Value("${app.client.shared-address-secret-file:}") String secretFile,
                           VisitorCookies visitors, Clock clock) {
        this(trustHeader ? resolveSecret(secret, secretFile) : null, visitors, clock);
    }

    ClientAddresses(String secret, VisitorCookies visitors, Clock clock) {
        this.secret = secret == null ? null : secret.getBytes(StandardCharsets.US_ASCII);
        this.visitors = visitors;
        this.clock = clock;
    }

    /**
     * Secret de l'en-tête : {@code SHARED_ADDRESS_SECRET} > {@code SHARED_ADDRESS_SECRET_FILE} (généré, droits 640,
     * s'il n'existe pas) ; aucun des deux ou valeur invalide => {@link IllegalStateException}.
     */
    static String resolveSecret(String secret, String secretFile) {
        String value;
        if (secret != null && !secret.isBlank()) {
            value = secret.trim();
        } else if (secretFile != null && !secretFile.isBlank()) {
            value = JwtSecrets.readOrCreate(Path.of(secretFile.trim()), "rw-r-----", "Shared address secret");
        } else {
            throw new IllegalStateException("TRUST_SHARED_ADDRESS_HEADER=true requires SHARED_ADDRESS_SECRET or "
                    + "SHARED_ADDRESS_SECRET_FILE (secret shared with the project's Nginx).");
        }
        if (!SECRET.matcher(value).matches()) {
            throw new IllegalStateException("The shared address secret must be 32 to 256 characters among "
                    + "A-Z, a-z, 0-9, '-' and '_'.");
        }
        return value;
    }

    /** L'en-tête est-il cru (secret configuré) ? */
    public boolean trustsSharedHeader() {
        return secret != null;
    }

    public ClientAddress of(HttpServletRequest request) {
        boolean shared = isShared(request.getHeader(SHARED_HEADER));
        if (!shared) {
            return new ClientAddress(request.getRemoteAddr(), false);
        }
        warn(request.getRemoteAddr());
        Optional<VisitorCookies.Visitor> visitor = visitors.present(request);
        if (visitor.isPresent() && visitors.mature(visitor.get())) {
            return new ClientAddress(request.getRemoteAddr(), true, visitor.get().id());
        }
        return new ClientAddress(request.getRemoteAddr(), true, null, visitor.isPresent());
    }

    private boolean isShared(String header) {
        return secret != null && header != null
                && MessageDigest.isEqual(secret, header.getBytes(StandardCharsets.US_ASCII));
    }

    private void warn(String ip) {
        Instant now = clock.instant();
        Instant last = lastWarning.get();
        if (now.isBefore(last.plus(WARNING_INTERVAL)) || !lastWarning.compareAndSet(last, now)) {
            return;
        }
        LOG.warn("Requests come from the trusted proxy {} without X-Forwarded-For: visitors share this address. "
                + "Per-address limits fall back to a per-browser cookie (LEARNAI_VISITOR, own limit once older than "
                + "VISITOR_COOKIE_MATURITY; younger cookies share REGISTER_NEW_VISITORS_MAX_ATTEMPTS, missing cookies share one "
                + "limit) and "
                + "REGISTER_SHARED_MAX_ATTEMPTS caps the address; configure the upstream proxy to send "
                + "X-Forwarded-For.", ip);
    }
}
