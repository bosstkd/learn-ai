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

    /**
     * Suivi de fichier d'un élément géré en ligne : version de base ({@code fileSha256}), version plus récente en
     * attente ({@code pendingFileSha256}, null = aucune) ; {@code baselineAdopted} = la base vient d'être fixée.
     */
    public record Tracking(String fileSha256, String pendingFileSha256, boolean baselineAdopted) {
    }

    /**
     * Story #115 : suivi d'un élément géré en ligne quand le fichier livré vaut {@code currentFileSha} (pur).
     * <ul>
     *   <li>base connue ({@code knownFileSha}) : en attente si le fichier en diffère, rien sinon ;</li>
     *   <li>base INCONNUE (élément modifié en ligne avant la story #114, qui n'enregistrait pas la version du fichier) :
     *   le fichier actuel DEVIENT la base, sans rien signaler (on ne peut pas savoir s'il a changé : le signaler
     *   « Newer file » à chaque élément ancien était presque toujours faux) ; une ancienne attente posée faute de
     *   base est effacée. Les changements suivants du fichier sont de nouveau détectés.</li>
     * </ul>
     */
    public static Tracking track(String knownFileSha, String currentFileSha) {
        if (knownFileSha == null) {
            return new Tracking(currentFileSha, null, true);
        }
        return new Tracking(knownFileSha, knownFileSha.equals(currentFileSha) ? null : currentFileSha, false);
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
