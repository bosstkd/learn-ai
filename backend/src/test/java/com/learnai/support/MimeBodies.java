package com.learnai.support;

import jakarta.mail.BodyPart;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import java.util.Optional;

/**
 * Story #152 : corps d'un email envoyé (texte seul, ou multipart texte + HTML) lus pour les assertions. Le message
 * est sauvegardé ({@code saveChanges}) avant lecture : les en-têtes MIME des parties sont alors fixés comme à
 * l'envoi réel.
 */
public final class MimeBodies {

    private MimeBodies() {
    }

    /** Version texte brut. */
    public static String plain(Part message) {
        return find(message, "text/plain").orElseThrow(() -> new AssertionError("No text/plain part"));
    }

    /** Version HTML (vide si l'email est en texte seul). */
    public static Optional<String> html(Part message) {
        return find(message, "text/html");
    }

    private static Optional<String> find(Part part, String type) {
        try {
            if (part instanceof jakarta.mail.internet.MimeMessage m) {
                m.saveChanges();
            }
            Object content = part.getContent();
            if (content instanceof Multipart multipart) {
                for (int i = 0; i < multipart.getCount(); i++) {
                    BodyPart child = multipart.getBodyPart(i);
                    Optional<String> found = find(child, type);
                    if (found.isPresent()) {
                        return found;
                    }
                }
                return Optional.empty();
            }
            return part.isMimeType(type) && content instanceof String text ? Optional.of(text) : Optional.empty();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
