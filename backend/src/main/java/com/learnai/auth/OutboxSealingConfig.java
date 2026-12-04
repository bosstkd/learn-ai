package com.learnai.auth;

import com.learnai.mail.LinkSealer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Clé de chiffrement des liens de la file d'envoi ({@code email_outbox}) : dérivée du secret JWT (HMAC-SHA256,
 * usage {@value #PURPOSE}), jamais stockée en base. Même clé sur toutes les instances partageant le secret ; un
 * secret changé rend illisibles les emails encore en file (abandonnés et signalés, le lien peut être redemandé).
 */
@Configuration
public class OutboxSealingConfig {

    static final String PURPOSE = "email-outbox-link";

    @Bean
    public LinkSealer outboxLinkSealer(JwtService jwt) {
        return new LinkSealer(jwt.derivedKey(PURPOSE));
    }
}
