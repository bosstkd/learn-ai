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
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

/**
 * Sessions ouvertes avec un mot de passe peut-être non conforme : la longueur d'un mot de passe ne se lit pas
 * dans son hash BCrypt, seule une connexion (mot de passe en clair) permet de la vérifier.
 * <ol>
 *   <li>Comptes dont la conformité à la règle de 12 caractères ({@link #EVIDENCE_POLICY_VERSION}) est PROUVÉE par
 *   leurs données (story #89, {@link #provenCompliant()}) : marqués {@code passwordPolicyVersion} =
 *   {@link #EVIDENCE_POLICY_VERSION}, sessions conservées. Preuves : champ {@code emailVerified} présent (écrit
 *   seulement par l'inscription avec vérification d'email, postérieure à la règle) ou {@code passwordChangedAt}
 *   présent (changement ou réinitialisation, qui imposent la règle).</li>
 *   <li>Les autres comptes dont la conformité à la règle actuelle ({@link PasswordPolicy#VERSION}) n'a jamais été
 *   constatée : sessions fermées. Leurs titulaires se reconnectent : mot de passe conforme => session et compte
 *   marqué conforme ; sinon changement imposé ({@link PasswordChangeRequiredException}).</li>
 * </ol>
 * Idempotente (rejouer ferme de nouveau les mêmes sessions). Les comptes créés ou dont le mot de passe a changé
 * depuis la règle ne sont donc plus déconnectés.
 */
@Component
public class UncheckedPasswordSessionsMigration implements DataMigration {

    public static final String ID = "004-revoke-sessions-of-unchecked-passwords";

    /**
     * Version de règle que prouvent les données d'un compte ({@link #provenCompliant()}) : la règle de 12
     * caractères. Une règle plus stricte ({@link PasswordPolicy#VERSION} > 2) ne peut pas se déduire ainsi.
     */
    static final int EVIDENCE_POLICY_VERSION = 2;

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
        String collection = mongo.getCollectionName(User.class);
        long proven = mongo.updateMulti(Query.query(new Criteria().andOperator(unchecked(EVIDENCE_POLICY_VERSION),
                        provenCompliant())),
                new Update().set("passwordPolicyVersion", EVIDENCE_POLICY_VERSION), collection).getModifiedCount();
        if (proven > 0) {
            LOG.info("{} account(s) recognised as compliant with the password policy from their data", proven);
        }
        Query unchecked = Query.query(unchecked(PasswordPolicy.VERSION));
        unchecked.fields().include("_id");
        List<Document> users = mongo.find(unchecked, Document.class, collection);
        for (Document user : users) {
            sessions.revokeAll(String.valueOf(user.get("_id")));
        }
        if (!users.isEmpty()) {
            LOG.info("Sessions closed for {} account(s) whose password was never checked against the policy",
                    users.size());
        }
        return users.size();
    }

    private static Criteria unchecked(int version) {
        return new Criteria().orOperator(Criteria.where("passwordPolicyVersion").is(null),
                Criteria.where("passwordPolicyVersion").lt(version));
    }

    /**
     * Comptes dont le mot de passe actuel a forcément été contrôlé par la règle de 12 caractères : inscrits avec
     * vérification d'email ({@code emailVerified} présent, vrai ou faux ; absent = compte antérieur) ou dont le mot
     * de passe a été changé/réinitialisé ({@code passwordChangedAt} présent).
     */
    static Criteria provenCompliant() {
        return new Criteria().orOperator(Criteria.where("emailVerified").ne(null),
                Criteria.where("passwordChangedAt").ne(null));
    }
}
