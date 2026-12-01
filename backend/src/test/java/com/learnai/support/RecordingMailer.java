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
 * les liens envoyés sont mémorisés. {@link #failNext()} simule une panne SMTP.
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
    private boolean failNext;

    @Override
    public synchronized void sendVerification(String to, String link) {
        if (failNext) {
            failNext = false;
            throw new MailDeliveryException("SMTP down", new RuntimeException("simulated"));
        }
        sent.add(new Sent(to, link));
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
        failNext = false;
    }
}
