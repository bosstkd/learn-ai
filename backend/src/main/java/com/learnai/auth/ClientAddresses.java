package com.learnai.auth;

import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Lit l'adresse cliente d'une requête ({@link ClientAddress}). L'en-tête {@link #SHARED_HEADER} n'est cru que si
 * {@code TRUST_SHARED_ADDRESS_HEADER=true} (images Docker : le backend n'est joignable qu'au travers de Nginx, qui
 * écrase toujours cet en-tête) ; sinon (développement, backend exposé) il est ignoré. Une adresse partagée est
 * signalée dans le journal (au plus une fois par heure) : le proxy amont devrait transmettre X-Forwarded-For.
 */
@Component
public class ClientAddresses {

    /** Posé par Nginx : 1 = requête d'un proxy de confiance sans X-Forwarded-For. */
    public static final String SHARED_HEADER = "X-LearnAI-Shared-Address";
    static final Duration WARNING_INTERVAL = Duration.ofHours(1);

    private static final Logger LOG = LoggerFactory.getLogger(ClientAddresses.class);

    private final boolean trustHeader;
    private final Clock clock;
    private final AtomicReference<Instant> lastWarning = new AtomicReference<>(Instant.MIN);

    public ClientAddresses(@Value("${app.client.trust-shared-address-header:false}") boolean trustHeader,
                           Clock clock) {
        this.trustHeader = trustHeader;
        this.clock = clock;
    }

    public ClientAddress of(HttpServletRequest request) {
        boolean shared = trustHeader && "1".equals(request.getHeader(SHARED_HEADER));
        if (shared) {
            warn(request.getRemoteAddr());
        }
        return new ClientAddress(request.getRemoteAddr(), shared);
    }

    private void warn(String ip) {
        Instant now = clock.instant();
        Instant last = lastWarning.get();
        if (now.isBefore(last.plus(WARNING_INTERVAL)) || !lastWarning.compareAndSet(last, now)) {
            return;
        }
        LOG.warn("Requests come from the trusted proxy {} without X-Forwarded-For: visitors share this address. "
                + "Per-address limits use REGISTER_SHARED_MAX_ATTEMPTS and the per-address login lock is off; "
                + "configure the upstream proxy to send X-Forwarded-For.", ip);
    }
}
