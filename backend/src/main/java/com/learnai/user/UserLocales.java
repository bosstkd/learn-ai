package com.learnai.user;

import java.util.List;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * Langue de l'interface d'un compte (story #116, {@link User#getLocale()}). Écriture CIBLÉE ({@code $set locale}) :
 * jamais de réécriture du document entier, qui écraserait une écriture concurrente (fuseau, mot de passe…).
 */
@Component
public class UserLocales {

    /** Langues de l'interface, dans l'ordre du sélecteur « FR | EN ». */
    public static final List<String> SUPPORTED = List.of("fr", "en");
    /** Motif de validation de la requête (même liste). */
    public static final String PATTERN = "fr|en";

    private final MongoTemplate mongo;

    /** Story #128 : langue du contenu gardée en mémoire, oubliée à chaque modification ({@code null} : aucune). */
    private ContentLanguages contentLanguages;

    public UserLocales(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setContentLanguages(ContentLanguages contentLanguages) {
        this.contentLanguages = contentLanguages;
    }

    public static boolean isSupported(String locale) {
        return locale != null && SUPPORTED.contains(locale);
    }

    /** Enregistre la langue ; {@code false} si le compte n'existe plus. */
    public boolean update(String userId, String locale) {
        if (!isSupported(locale)) {
            throw new IllegalArgumentException("Unsupported locale: " + locale);
        }
        boolean updated = mongo.updateFirst(Query.query(Criteria.where("_id").is(userId)),
                Update.update("locale", locale), User.class).getMatchedCount() > 0;
        if (contentLanguages != null) {
            contentLanguages.forget(userId);
        }
        return updated;
    }
}
