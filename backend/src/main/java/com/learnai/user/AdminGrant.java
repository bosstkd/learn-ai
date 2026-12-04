package com.learnai.user;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Rôle administrateur ACCORDÉ en ligne (story #103, collection {@code admin_grants}) par un autre administrateur :
 * {@code _id} = email normalisé du compte, {@code grantedBy} = email de l'administrateur qui l'a accordé. Les comptes
 * {@code ADMIN_EMAILS} (propriétaires) ne sont pas stockés.
 */
@Document(collection = "admin_grants")
public record AdminGrant(@Id String email, String grantedBy, Instant grantedAt) {
}
