package com.learnai.auth;

import com.learnai.mail.EmailKind;
import com.learnai.mail.OutgoingEmail;
import com.learnai.user.LearnerTimeZones;
import com.learnai.user.User;
import java.time.Instant;

/**
 * Story #117 : email lié au compte rédigé dans la LANGUE DU PROFIL au moment de la mise en file ({@code User.locale},
 * absente = anglais) et daté dans le FUSEAU effectif de l'apprenant ({@link LearnerTimeZones}, défaut de
 * l'application s'il n'en a déclaré aucun ; {@code zones} absent = UTC, tests unitaires).
 */
final class AccountEmails {

    private AccountEmails() {
    }

    static OutgoingEmail of(EmailKind kind, User user, String link, Instant expiresAt, LearnerTimeZones zones) {
        String zone = zones == null ? null : zones.zoneOfAccount(user).getId();
        return new OutgoingEmail(kind, user.getEmail(), link, expiresAt, user.getLocale(), zone);
    }
}
