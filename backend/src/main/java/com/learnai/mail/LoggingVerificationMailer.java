package com.learnai.mail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Développement sans SMTP (MAIL_HOST vide) : le lien est écrit dans le journal au lieu d'être envoyé.
 * À ne pas utiliser en production (un avertissement est émis au démarrage).
 */
public class LoggingVerificationMailer implements VerificationMailer {

    private static final Logger LOG = LoggerFactory.getLogger(LoggingVerificationMailer.class);

    @Override
    public void sendVerification(String to, String link) {
        LOG.info("MAIL_HOST is not set: verification email for {} not sent. Link: {}", to, link);
    }

    @Override
    public void sendAccountExists(String to, String signInLink) {
        LOG.info("MAIL_HOST is not set: account-exists notice for {} not sent. Sign-in link: {}", to, signInLink);
    }

    @Override
    public void sendOperatorAlert(String to, String text) {
        LOG.warn("MAIL_HOST is not set: operator alert for {} not sent:\n{}", to, text);
    }
}
