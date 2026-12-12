package com.learnai.mail;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;

/**
 * File d'envoi persistante (MongoDB, collection {@code email_outbox}) : {@link #enqueue} enregistre l'email puis
 * confie l'envoi à un fil d'exécution dédié ; la requête HTTP rend la main sans attendre le serveur SMTP.
 * <p>
 * Échec d'envoi : nouvelle tentative après {@code MAIL_RETRY_DELAY}, doublé à chaque échec, jusqu'à
 * {@code MAIL_MAX_ATTEMPTS} tentatives, puis abandon signalé par {@link MailAlerts} (métrique + alerte à
 * l'exploitant). Le lien est stocké chiffré ({@link LinkSealer}) et déchiffré à l'envoi ; un lien illisible (clé
 * changée) est abandonné de même. Plafond global {@link MailVolumeLimiter} vérifié à la mise en file.
 * Les emails dus (nouvelles tentatives, ou envoi
 * interrompu par un redémarrage) sont repris toutes les {@code MAIL_OUTBOX_POLL_INTERVAL} par
 * {@link #deliverDue()}. Plusieurs instances : chaque envoi est réservé par une écriture atomique (bail
 * {@code lease}) ; un email n'est envoyé qu'une fois, sauf panne pendant l'envoi (il est alors renvoyé à la fin
 * du bail : livraison « au moins une fois »).
 * <p>
 * {@code MAIL_ASYNC=false} : envoi dans le fil de la requête (tests) ; les échecs restent gérés par la file.
 */
@Service
public class EmailOutbox implements MailQueue, DisposableBean {

    private static final Logger LOG = LoggerFactory.getLogger(EmailOutbox.class);
    private static final int BATCH = 50;

    private final MongoTemplate mongo;
    private final VerificationMailer mailer;
    private final Clock clock;
    private final int maxAttempts;
    private final Duration retryDelay;
    private final Duration lease;
    private final Executor executor;
    private final LinkSealer sealer;
    private final MailVolumeLimiter volume;
    private final MailAlerts alerts;

    @Autowired
    public EmailOutbox(MongoTemplate mongo, VerificationMailer mailer, Clock clock,
                       @Value("${app.mail.outbox.max-attempts:6}") int maxAttempts,
                       @Value("${app.mail.outbox.retry-delay:PT1M}") Duration retryDelay,
                       @Value("${app.mail.outbox.lease:PT2M}") Duration lease,
                       @Value("${app.mail.outbox.async:true}") boolean async,
                       LinkSealer sealer, MailVolumeLimiter volume, MailAlerts alerts) {
        this(mongo, mailer, clock, maxAttempts, retryDelay, lease, async ? newExecutor() : new SyncTaskExecutor(),
                sealer, volume, alerts);
    }

    public EmailOutbox(MongoTemplate mongo, VerificationMailer mailer, Clock clock, int maxAttempts,
                       Duration retryDelay, Duration lease, Executor executor,
                       LinkSealer sealer, MailVolumeLimiter volume, MailAlerts alerts) {
        if (maxAttempts < 1 || retryDelay.isNegative() || lease.isNegative() || lease.isZero()) {
            throw new IllegalStateException("MAIL_MAX_ATTEMPTS must be >= 1, MAIL_RETRY_DELAY >= 0 and the lease > 0.");
        }
        this.mongo = mongo;
        this.mailer = mailer;
        this.clock = clock;
        this.maxAttempts = maxAttempts;
        this.retryDelay = retryDelay;
        this.lease = lease;
        this.executor = executor;
        this.sealer = sealer;
        this.volume = volume;
        this.alerts = alerts;
    }

    private static Executor newExecutor() {
        ThreadPoolTaskExecutor pool = new ThreadPoolTaskExecutor();
        pool.setCorePoolSize(2);
        pool.setMaxPoolSize(2);
        pool.setQueueCapacity(1000);
        pool.setThreadNamePrefix("mail-");
        pool.setWaitForTasksToCompleteOnShutdown(true);
        pool.setAwaitTerminationSeconds(15);
        pool.initialize();
        return pool;
    }

    @Override
    public boolean enqueue(OutgoingEmail email) {
        boolean allowed;
        try {
            allowed = volume.tryAcquire();
        } catch (DataAccessException e) {
            LOG.error("Email of type {} refused: the global email counter is unavailable.", email.kind(), e);
            return false;
        }
        if (!allowed) {
            alerts.rejected(email.kind(), volume.max(), volume.window()).ifPresent(this::store);
            return false;
        }
        return store(email);
    }

    @Override
    public void alertOperator(String reason, String text) {
        alerts.operator(reason, text).ifPresent(this::store);
    }

    /** Enregistre puis lance l'envoi (sans plafond global : alertes à l'exploitant). */
    private boolean store(OutgoingEmail email) {
        Instant now = clock.instant();
        OutboxEmail entry = new OutboxEmail(email, now, sealer);
        try {
            mongo.save(entry); // remplace l'email du même type en attente pour cette adresse
        } catch (DataAccessException e) {
            LOG.error("Email of type {} could not be queued.", email.kind(), e);
            return false;
        }
        try {
            executor.execute(() -> deliver(entry.getId()));
        } catch (TaskRejectedException e) {
            LOG.warn("Mail executor saturated: email {} will be sent by the next outbox poll.", entry.getId());
        }
        return true;
    }

    @Override
    public void cancel(String to) {
        mongo.remove(Query.query(Criteria.where("to").is(to)), OutboxEmail.class);
    }

    /** Envoie les emails dont la tentative est due (planifié ; appelable directement). @return emails remis */
    @Scheduled(initialDelayString = "${app.mail.outbox.poll-interval:PT30S}",
            fixedDelayString = "${app.mail.outbox.poll-interval:PT30S}")
    public int deliverDue() {
        Instant now = clock.instant();
        Query due = Query.query(Criteria.where("nextAttemptAt").lte(now).and("expiresAt").gt(now)
                        .and("sealedLink").exists(true))
                .with(Sort.by("nextAttemptAt")).limit(BATCH);
        due.fields().include("_id");
        List<OutboxEmail> batch = mongo.find(due, OutboxEmail.class);
        int delivered = 0;
        for (OutboxEmail email : batch) {
            if (deliver(email.getId())) {
                delivered++;
            }
        }
        return delivered;
    }

    /**
     * Réserve puis envoie un email s'il est dû et non expiré.
     *
     * @return {@code true} si l'email a été remis au serveur SMTP
     */
    public boolean deliver(String id) {
        Instant now = clock.instant();
        String claim = UUID.randomUUID().toString();
        OutboxEmail email = mongo.findAndModify(
                Query.query(Criteria.where("_id").is(id).and("nextAttemptAt").lte(now).and("expiresAt").gt(now)
                        .and("sealedLink").exists(true)),
                new Update().set("claim", claim).set("nextAttemptAt", now.plus(lease)),
                FindAndModifyOptions.options().returnNew(true), OutboxEmail.class);
        if (email == null) {
            return false; // déjà envoyé, réservé par une autre instance, pas encore dû ou expiré
        }
        Query mine = Query.query(Criteria.where("_id").is(id).and("claim").is(claim));
        String link;
        String unsubscribeLink;
        String courseLink;
        try {
            link = email.link(sealer);
            unsubscribeLink = email.unsubscribeLink(sealer);
            courseLink = email.courseLink(sealer);
        } catch (LinkSealer.UnreadableLinkException e) {
            abandon(email, mine, email.getAttempts(), e);
            return false;
        }
        try {
            send(email, link, unsubscribeLink, courseLink);
        } catch (RuntimeException e) {
            failed(email, mine, e);
            return false;
        }
        mongo.remove(mine, OutboxEmail.class);
        return true;
    }

    private void send(OutboxEmail email, String link, String unsubscribeLink, String courseLink) {
        switch (email.getKind()) {
            case VERIFICATION -> mailer.sendVerification(email.getTo(), link, email.context());
            case ACCOUNT_EXISTS -> mailer.sendAccountExists(email.getTo(), link, email.context());
            case PASSWORD_RESET -> mailer.sendPasswordReset(email.getTo(), link, email.context());
            case REVIEW_REMINDER -> mailer.sendReviewReminder(email.getTo(), link, unsubscribeLink,
                    courseLink, email.getCount() == null ? 0 : email.getCount(),
                    email.getStreak() == null ? 0 : email.getStreak(), email.context());
            case OPERATOR_ALERT -> mailer.sendOperatorAlert(email.getTo(), link);
        }
    }

    private void failed(OutboxEmail email, Query mine, RuntimeException error) {
        int attempts = email.getAttempts() + 1;
        if (attempts >= maxAttempts) {
            abandon(email, mine, attempts, error);
            return;
        }
        Instant next = clock.instant().plus(retryDelay(attempts));
        mongo.updateFirst(mine, new Update().set("attempts", attempts).set("nextAttemptAt", next)
                .set("lastError", String.valueOf(error.getMessage())).unset("claim"), OutboxEmail.class);
        LOG.warn("Email {} could not be sent (attempt {}/{}), next attempt at {}.", email.getId(), attempts,
                maxAttempts, next, error);
    }

    private void abandon(OutboxEmail email, Query mine, int attempts, RuntimeException error) {
        mongo.remove(mine, OutboxEmail.class);
        LOG.debug("Email {} abandoned.", email.getId(), error);
        alerts.abandoned(email.getKind(), email.getTo(), attempts, String.valueOf(error.getMessage()))
                .ifPresent(this::store);
    }

    /** Délai avant la tentative suivant le n-ième échec : {@code retryDelay × 2^(n-1)} (fonction pure). */
    Duration retryDelay(int failedAttempts) {
        return retryDelay.multipliedBy(1L << Math.min(failedAttempts - 1, 20));
    }

    @Override
    public void destroy() {
        if (executor instanceof ThreadPoolTaskExecutor pool) {
            pool.shutdown();
        }
    }
}
