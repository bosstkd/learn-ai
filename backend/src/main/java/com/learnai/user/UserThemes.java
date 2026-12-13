package com.learnai.user;

import java.util.List;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * Thème de l'interface d'un compte (story #149, {@link User#getTheme()}) : {@code light}, {@code dark} ou
 * {@code null} (= suivre {@code prefers-color-scheme}). Écriture CIBLÉE comme {@link UserLocales} : {@code $set theme}
 * (ou {@code $unset theme} pour revenir au système), jamais de réécriture du document entier.
 */
@Component
public class UserThemes {

    /** Thèmes enregistrables, dans l'ordre du sélecteur (le 3e choix « Système » = {@code null}). */
    public static final List<String> SUPPORTED = List.of("light", "dark");
    /** Motif de validation de la requête (même liste ; {@code null} accepté à part). */
    public static final String PATTERN = "light|dark";

    private final MongoTemplate mongo;

    public UserThemes(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    public static boolean isSupported(String theme) {
        return theme != null && SUPPORTED.contains(theme);
    }

    /** Enregistre le thème ({@code null} = système) ; {@code false} si le compte n'existe plus. */
    public boolean update(String userId, String theme) {
        if (theme != null && !isSupported(theme)) {
            throw new IllegalArgumentException("Unsupported theme: " + theme);
        }
        Update update = theme == null ? new Update().unset("theme") : Update.update("theme", theme);
        return mongo.updateFirst(Query.query(Criteria.where("_id").is(userId)), update, User.class).getMatchedCount() > 0;
    }
}
