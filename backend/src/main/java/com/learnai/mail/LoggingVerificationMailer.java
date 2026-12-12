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
    public void sendAccountExists(String to, String appUrl) {
        LOG.info("MAIL_HOST is not set: account-exists notice for {} not sent. Application: {}", to, appUrl);
    }

    @Override
    public void sendPasswordReset(String to, String link) {
        LOG.info("MAIL_HOST is not set: password reset email for {} not sent. Link: {}", to, link);
    }

    @Override
    public void sendReviewReminder(String to, String link, int dueCount, EmailContext context) {
        LOG.info("MAIL_HOST is not set: review reminder for {} ({} cards due) not sent. Link: {}", to, dueCount,
                link);
    }

    @Override
    public void sendReviewReminder(String to, String link, String unsubscribeLink, int dueCount,
                                   EmailContext context) {
        LOG.info("MAIL_HOST is not set: review reminder for {} ({} cards due) not sent. Link: {} Unsubscribe: {}",
                to, dueCount, link, unsubscribeLink);
    }

    @Override
    public void sendReviewReminder(String to, String link, String unsubscribeLink, String courseLink, int dueCount,
                                   EmailContext context) {
        LOG.info("MAIL_HOST is not set: review reminder for {} ({} cards due) not sent. Link: {} Lesson: {} "
                + "Unsubscribe: {}", to, dueCount, link, courseLink, unsubscribeLink);
    }

    @Override
    public void sendReviewReminder(String to, String link, String unsubscribeLink, String courseLink, int dueCount,
                                   int streak, EmailContext context) {
        LOG.info("MAIL_HOST is not set: daily reminder for {} ({} cards due, {}-day streak) not sent. Link: {} "
                + "Lesson: {} Unsubscribe: {}", to, dueCount, streak, link, courseLink, unsubscribeLink);
    }

    @Override
    public void sendOperatorAlert(String to, String text) {
        LOG.warn("MAIL_HOST is not set: operator alert for {} not sent:\n{}", to, text);
    }
}
