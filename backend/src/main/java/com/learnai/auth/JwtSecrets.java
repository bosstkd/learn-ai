package com.learnai.auth;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.Base64;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Choix de la clé HMAC des jetons, par ordre de priorité :
 * <ol>
 *   <li>{@code JWT_SECRET} (>= 32 octets) ;</li>
 *   <li>{@code JWT_SECRET_FILE} : secret lu dans ce fichier, généré aléatoirement (droits 600) s'il
 *       n'existe pas encore => les sessions survivent aux redémarrages (volume persistant) ;</li>
 *   <li>sinon, si {@code JWT_SECRET_REQUIRED=true} (image Docker = production) : démarrage refusé ;</li>
 *   <li>sinon (développement, tests) : clé aléatoire, sessions perdues au redémarrage.</li>
 * </ol>
 */
public final class JwtSecrets {

    private static final Logger LOG = LoggerFactory.getLogger(JwtSecrets.class);
    static final int MIN_BYTES = 32;
    private static final int GENERATED_BYTES = 48;
    private static final SecureRandom RANDOM = new SecureRandom();

    private JwtSecrets() {
    }

    /** Octets de la clé HMAC ; lève {@link IllegalStateException} si la configuration est invalide. */
    public static byte[] resolve(String secret, String secretFile, boolean required) {
        if (secret != null && !secret.isBlank()) {
            return checked(secret, "JWT_SECRET");
        }
        if (secretFile != null && !secretFile.isBlank()) {
            return checked(readOrCreate(Path.of(secretFile.trim()), "rw-------", "JWT secret"), "JWT_SECRET_FILE");
        }
        if (required) {
            throw new IllegalStateException("JWT_SECRET (or JWT_SECRET_FILE) is required: "
                    + "set a secret of at least 32 bytes (openssl rand -base64 48).");
        }
        LOG.warn("JWT_SECRET is not set: using a random key; sessions will not survive a restart.");
        byte[] random = new byte[MIN_BYTES];
        RANDOM.nextBytes(random);
        return random;
    }

    private static byte[] checked(String secret, String source) {
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < MIN_BYTES) {
            throw new IllegalStateException(source + " must be at least 32 bytes long.");
        }
        return bytes;
    }

    /**
     * Secret lu dans {@code file}, généré (48 octets aléatoires, base64url) avec les droits POSIX
     * {@code permissions} s'il n'existe pas encore ; {@code label} sert aux messages.
     */
    public static String readOrCreate(Path file, String permissions, String label) {
        try {
            if (!Files.exists(file)) {
                create(file, permissions, label);
            }
            return Files.readString(file, StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read or create the " + label + " file " + file, e);
        }
    }

    private static void create(Path file, String permissions, String label) throws IOException {
        byte[] random = new byte[GENERATED_BYTES];
        RANDOM.nextBytes(random);
        String secret = Base64.getUrlEncoder().withoutPadding().encodeToString(random);
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        try {
            Files.writeString(file, secret + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE);
        } catch (FileAlreadyExistsException e) {
            return; // créé entre-temps par une autre instance : on le relit.
        }
        try {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString(permissions));
        } catch (UnsupportedOperationException e) {
            // Système de fichiers non POSIX : droits par défaut.
        }
        LOG.info("{} generated in {}", label, file);
    }
}
