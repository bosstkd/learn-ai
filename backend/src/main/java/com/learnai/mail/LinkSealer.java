package com.learnai.mail;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Chiffrement authentifié (AES-256-GCM) du lien d'un email en attente dans {@code email_outbox} : le jeton de
 * vérification n'est jamais écrit en clair en base. Clé fournie par l'application (dérivée du secret JWT, voir
 * {@code auth.OutboxSealingConfig}) : une lecture de la base seule ne révèle pas le lien. Données associées =
 * identifiant de l'email : un lien chiffré recopié dans un autre document est refusé.
 * Format : Base64 URL de {@code IV (12 octets) || texte chiffré + étiquette}.
 */
public final class LinkSealer {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecretKeySpec key;

    public LinkSealer(byte[] key) {
        if (key == null || key.length != 32) {
            throw new IllegalArgumentException("The outbox key must be 32 bytes (AES-256).");
        }
        this.key = new SecretKeySpec(Arrays.copyOf(key, key.length), "AES");
    }

    /** Clé aléatoire (tests ; liens illisibles après redémarrage). */
    public static LinkSealer random() {
        byte[] key = new byte[32];
        RANDOM.nextBytes(key);
        return new LinkSealer(key);
    }

    public String seal(String plaintext, String associatedData) {
        try {
            byte[] iv = new byte[IV_BYTES];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(associatedData.getBytes(StandardCharsets.UTF_8));
            byte[] sealed = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[IV_BYTES + sealed.length];
            System.arraycopy(iv, 0, out, 0, IV_BYTES);
            System.arraycopy(sealed, 0, out, IV_BYTES, sealed.length);
            return Base64.getUrlEncoder().withoutPadding().encodeToString(out);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Email link could not be sealed.", e);
        }
    }

    /** @throws UnreadableLinkException lien altéré, d'un autre email ou chiffré avec une autre clé */
    public String open(String sealed, String associatedData) {
        try {
            byte[] in = Base64.getUrlDecoder().decode(sealed);
            if (in.length <= IV_BYTES) {
                throw new UnreadableLinkException(null);
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, in, 0, IV_BYTES));
            cipher.updateAAD(associatedData.getBytes(StandardCharsets.UTF_8));
            return new String(cipher.doFinal(in, IV_BYTES, in.length - IV_BYTES), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException | NullPointerException e) {
            throw new UnreadableLinkException(e);
        }
    }

    /** Lien chiffré illisible (clé changée : JWT_SECRET renouvelé ou clé aléatoire perdue au redémarrage). */
    public static final class UnreadableLinkException extends RuntimeException {
        UnreadableLinkException(Throwable cause) {
            super("The queued email link cannot be decrypted (key changed or data altered).", cause);
        }
    }
}
