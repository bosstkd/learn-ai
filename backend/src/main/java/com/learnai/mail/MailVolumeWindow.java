package com.learnai.mail;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/** Compteur d'emails mis en file pendant une fenêtre fixe (collection {@code email_volume}, toutes instances). */
@Document(collection = "email_volume")
public class MailVolumeWindow {

    /** Début de la fenêtre (epoch ms). */
    @Id
    private String id;

    private long count;

    @Indexed(name = "ttl_email_volume", expireAfter = "0s")
    private Instant expiresAt;

    protected MailVolumeWindow() {
    }

    public String getId() {
        return id;
    }

    public long getCount() {
        return count;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }
}
