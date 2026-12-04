package com.learnai.user;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Rôle ADMINISTRATEUR (story #102) : comptes désignés par l'exploitant ({@code ADMIN_EMAILS}, emails séparés par
 * des virgules, normalisés comme à l'inscription ; vide = aucun administrateur). Aucun rôle n'est stocké en base :
 * retirer un email de la liste retire le droit à la requête suivante. Un administrateur reçoit l'autorité
 * {@link #ROLE} (filtre JWT), exigée sur {@code /api/admin/**}.
 */
@Component
public class AdminAccounts {

    /** Autorité Spring Security (sans le préfixe {@code ROLE_} : {@code hasRole("ADMIN")}). */
    public static final String ROLE = "ADMIN";

    private final Set<String> emails;

    public AdminAccounts(@Value("${app.admin.emails:}") String emails) {
        this.emails = Arrays.stream(emails == null ? new String[0] : emails.split(","))
                .map(AdminAccounts::normalize).filter(e -> !e.isEmpty()).collect(Collectors.toUnmodifiableSet());
    }

    /** Aucun administrateur (tests unitaires). */
    public static AdminAccounts none() {
        return new AdminAccounts("");
    }

    public boolean isAdmin(String email) {
        return email != null && emails.contains(normalize(email));
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
