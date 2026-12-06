package com.learnai.roadmap;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/**
 * Story #114 : empreinte (SHA-256) de la version LIVRÉE d'un cours, d'une étape ou d'un contenu, enregistrée par les
 * seeders. Un élément modifié en ligne garde l'empreinte du fichier sur lequel sa modification s'appuie
 * ({@code fileSha256}) ; quand le fichier livré change ensuite, la nouvelle empreinte est notée
 * ({@code pendingFileSha256}, avertissement au démarrage, signalée dans l'administration) au lieu d'être ignorée en
 * silence : l'administrateur peut alors rendre la main au fichier ({@code revert}).
 */
public final class FileVersions {

    private FileVersions() {
    }

    /** Cours tel que décrit par le fichier de roadmap (étape, titre, résumé ; le rang dépend des voisins). */
    public static String course(String stepId, String title, String summary) {
        return sha256("course", stepId, title, summary);
    }

    /** Étape telle que décrite par le fichier ({@code prerequisites} null = étape précédente, distinct de []). */
    public static String step(String title, String description, List<String> prerequisites) {
        return sha256("step", title, description, prerequisites == null ? "\u0000previous" : String.join(",", prerequisites));
    }

    /** Markdown d'un cours (fins de ligne normalisées, comme le registre de relecture). */
    public static String markdown(String markdown) {
        return sha256("markdown", markdown == null ? "" : markdown.replace("\r\n", "\n"));
    }

    static String sha256(String... parts) {
        StringBuilder text = new StringBuilder();
        for (String part : parts) {
            text.append(part == null ? "\u0000" : part).append('\n');
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
