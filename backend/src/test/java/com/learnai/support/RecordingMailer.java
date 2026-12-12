package com.learnai.support;

import com.learnai.mail.MailDeliveryException;
import com.learnai.mail.VerificationMailer;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

/**
 * Remplace l'envoi d'email dans tous les tests Spring (détecté par le scan de composants, {@code @Primary}) :
 * les liens envoyés (vérification ; avis « compte existant » à part) sont mémorisés. {@link #failNext()} simule une panne SMTP.
 */
@Component
@Primary
public class RecordingMailer implements VerificationMailer {

    public record Sent(String to, String link) {

        public String token() {
            String rest = link.substring(link.indexOf("token=") + "token=".length());
            int end = rest.indexOf('&'); // story #132 : « &lang=fr » après le jeton
            return end < 0 ? rest : rest.substring(0, end);
        }
    }

    private final List<Sent> sent = new ArrayList<>();
    private final List<Sent> accountNotices = new ArrayList<>();
    private final List<Sent> operatorAlerts = new ArrayList<>();
    private final List<Sent> passwordResets = new ArrayList<>();
    private final List<Reminder> reminders = new ArrayList<>();
    private boolean failNext;
    /** Story #117 : langue, fuseau et expiration du dernier email de chaque destinataire. */
    private final java.util.Map<String, com.learnai.mail.EmailContext> contexts = new java.util.HashMap<>();

    @Override
    public synchronized void sendVerification(String to, String link) {
        if (failNext) {
            failNext = false;
            throw new MailDeliveryException("SMTP down", new RuntimeException("simulated"));
        }
        sent.add(new Sent(to, link));
    }

    @Override
    public synchronized void sendPasswordReset(String to, String link) {
        if (failNext) {
            failNext = false;
            throw new MailDeliveryException("SMTP down", new RuntimeException("simulated"));
        }
        passwordResets.add(new Sent(to, link));
    }

    /** Liens de réinitialisation du mot de passe envoyés à {@code to} (ordre d'envoi). */
    public synchronized List<Sent> passwordResets(String to) {
        return passwordResets.stream().filter(s -> s.to().equals(to)).toList();
    }

    @Override
    public synchronized void sendAccountExists(String to, String signInLink) {
        if (failNext) {
            failNext = false;
            throw new MailDeliveryException("SMTP down", new RuntimeException("simulated"));
        }
        accountNotices.add(new Sent(to, signInLink));
    }

    @Override
    public synchronized void sendVerification(String to, String link, com.learnai.mail.EmailContext context) {
        sendVerification(to, link);
        contexts.put(to, context);
    }

    @Override
    public synchronized void sendPasswordReset(String to, String link, com.learnai.mail.EmailContext context) {
        sendPasswordReset(to, link);
        contexts.put(to, context);
    }

    @Override
    public synchronized void sendAccountExists(String to, String appUrl, com.learnai.mail.EmailContext context) {
        sendAccountExists(to, appUrl);
        contexts.put(to, context);
    }

    /** Story #32 : rappel de révision envoyé (lien de révision, cartes dues, langue/fuseau). */
    public record Reminder(String to, String link, int dueCount, com.learnai.mail.EmailContext context,
                           String unsubscribeLink, String courseLink, int streak) {

        public Reminder(String to, String link, int dueCount, com.learnai.mail.EmailContext context,
                        String unsubscribeLink, String courseLink) {
            this(to, link, dueCount, context, unsubscribeLink, courseLink, 0);
        }

        /** Story #146 : jeton du lien de désinscription (jusqu'au « & »). */
        public String unsubscribeToken() {
            String rest = unsubscribeLink.substring(unsubscribeLink.indexOf("token=") + "token=".length());
            int amp = rest.indexOf('&');
            return amp < 0 ? rest : rest.substring(0, amp);
        }
    }

    @Override
    public synchronized void sendReviewReminder(String to, String link, int dueCount,
                                                com.learnai.mail.EmailContext context) {
        sendReviewReminder(to, link, null, dueCount, context);
    }

    @Override
    public synchronized void sendReviewReminder(String to, String link, String unsubscribeLink, int dueCount,
                                                com.learnai.mail.EmailContext context) {
        sendReviewReminder(to, link, unsubscribeLink, null, dueCount, context);
    }

    @Override
    public synchronized void sendReviewReminder(String to, String link, String unsubscribeLink, String courseLink,
                                                int dueCount, com.learnai.mail.EmailContext context) {
        sendReviewReminder(to, link, unsubscribeLink, courseLink, dueCount, 0, context);
    }

    /** Story #62 : rappel quotidien avec la série en cours. */
    @Override
    public synchronized void sendReviewReminder(String to, String link, String unsubscribeLink, String courseLink,
                                                int dueCount, int streak, com.learnai.mail.EmailContext context) {
        if (failNext) {
            failNext = false;
            throw new MailDeliveryException("SMTP down", new RuntimeException("simulated"));
        }
        reminders.add(new Reminder(to, link, dueCount, context, unsubscribeLink, courseLink, streak));
        contexts.put(to, context);
    }

    /** Rappels de révision envoyés à {@code to} (ordre d'envoi). */
    public synchronized List<Reminder> reminders(String to) {
        return reminders.stream().filter(r -> r.to().equals(to)).toList();
    }

    /** Langue et fuseau du dernier email envoyé à {@code to} (story #117). */
    public synchronized Optional<com.learnai.mail.EmailContext> lastContext(String to) {
        return Optional.ofNullable(contexts.get(to));
    }

    @Override
    public synchronized void sendOperatorAlert(String to, String text) {
        operatorAlerts.add(new Sent(to, text));
    }

    /** Alertes envoyées à l'exploitant ({@code link} = texte de l'alerte). */
    public synchronized List<Sent> operatorAlerts() {
        return List.copyOf(operatorAlerts);
    }

    /** Avis « un compte existe déjà » envoyés à {@code to} (lien = adresse publique de l'application). */
    public synchronized List<Sent> accountNotices(String to) {
        return accountNotices.stream().filter(s -> s.to().equals(to)).toList();
    }

    public synchronized List<Sent> sent(String to) {
        return sent.stream().filter(s -> s.to().equals(to)).toList();
    }

    public synchronized Optional<Sent> last(String to) {
        List<Sent> mine = sent(to);
        return mine.isEmpty() ? Optional.empty() : Optional.of(mine.get(mine.size() - 1));
    }

    public synchronized void failNext() {
        failNext = true;
    }

    public synchronized void clear() {
        sent.clear();
        accountNotices.clear();
        operatorAlerts.clear();
        passwordResets.clear();
        reminders.clear();
        contexts.clear();
        failNext = false;
    }
}
