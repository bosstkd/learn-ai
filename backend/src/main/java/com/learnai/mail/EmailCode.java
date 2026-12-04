package com.learnai.mail;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * Code à coller recopié dans les emails : le jeton {@code token} du lien. Utilisable sur les pages « Enter the
 * code » de l'interface même quand l'adresse du lien est inutilisable (APP_PUBLIC_URL d'un autre hôte, p. ex.
 * l'environnement de test sans adresse publique fournie). Aucune exposition nouvelle : le lien contient déjà le
 * jeton. Pur, testable.
 */
public final class EmailCode {

    private EmailCode() {
    }

    /** {@code https://h/verify-email?token=abc} -> {@code abc} ; vide si le lien n'a pas de jeton. */
    public static Optional<String> of(String link) {
        if (link == null) {
            return Optional.empty();
        }
        String query;
        try {
            query = URI.create(link).getRawQuery();
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        if (query == null) {
            return Optional.empty();
        }
        for (String pair : query.split("&")) {
            if (pair.startsWith("token=") && pair.length() > "token=".length()) {
                return Optional.of(URLDecoder.decode(pair.substring("token=".length()), StandardCharsets.UTF_8));
            }
        }
        return Optional.empty();
    }

    /** Paragraphe ajouté sous le lien (vide sans jeton). */
    static String paragraph(String link, String page) {
        return of(link).map(code -> """

                Link not working? Open learn AI, go to %s and paste this code:

                %s
                """.formatted(page, code)).orElse("");
    }
}
