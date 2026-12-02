package com.learnai.auth;

import com.learnai.migration.DataMigration;
import com.learnai.user.User;
import java.util.List;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

/**
 * Sessions ouvertes avec un mot de passe peut-être non conforme : la longueur d'un mot de passe ne se lit pas
 * dans son hash BCrypt, seule une connexion (mot de passe en clair) permet de la vérifier. Ferme donc, une fois
 * par base, toutes les sessions des comptes dont la conformité à la règle actuelle ({@link PasswordPolicy#VERSION})
 * n'a jamais été constatée ({@code User.passwordPolicyVersion} absent ou inférieur). Leurs titulaires se
 * reconnectent : mot de passe conforme => session et compte marqué conforme ; sinon changement imposé
 * ({@link PasswordChangeRequiredException}). Idempotente (rejouer ferme de nouveau les mêmes sessions).
 * Les comptes créés ou dont le mot de passe a changé depuis la règle ne sont pas concernés.
 */
@Component
public class UncheckedPasswordSessionsMigration implements DataMigration {

    public static final String ID = "004-revoke-sessions-of-unchecked-passwords";

    private static final Logger LOG = LoggerFactory.getLogger(UncheckedPasswordSessionsMigration.class);

    private final MongoTemplate mongo;
    private final SessionService sessions;

    public UncheckedPasswordSessionsMigration(MongoTemplate mongo, SessionService sessions) {
        this.mongo = mongo;
        this.sessions = sessions;
    }

    @Override
    public String id() {
        return ID;
    }

    /** @return nombre de comptes dont les sessions ont été fermées */
    @Override
    public int migrate() {
        Query unchecked = Query.query(new Criteria().orOperator(
                Criteria.where("passwordPolicyVersion").is(null),
                Criteria.where("passwordPolicyVersion").lt(PasswordPolicy.VERSION)));
        unchecked.fields().include("_id");
        List<Document> users = mongo.find(unchecked, Document.class, mongo.getCollectionName(User.class));
        for (Document user : users) {
            sessions.revokeAll(String.valueOf(user.get("_id")));
        }
        if (!users.isEmpty()) {
            LOG.info("Sessions closed for {} account(s) whose password was never checked against the policy",
                    users.size());
        }
        return users.size();
    }
}
