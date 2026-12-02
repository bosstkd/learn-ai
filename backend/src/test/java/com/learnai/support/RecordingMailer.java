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
            return link.substring(link.indexOf("token=") + "token=".length());
        }
    }

    private final List<Sent> sent = new ArrayList<>();
    private final List<Sent> accountNotices = new ArrayList<>();
    private final List<Sent> operatorAlerts = new ArrayList<>();
    private final List<Sent> passwordResets = new ArrayList<>();
    private boolean failNext;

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
        failNext = false;
    }
}
