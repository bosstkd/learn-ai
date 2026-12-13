package com.learnai.user;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

/** Compte apprenant. Le mot de passe n'est jamais stocké en clair : seul le hash BCrypt l'est. */
@Document(collection = "users")
// Story #104 : plus anciens comptes en attente d'abord (PendingAccountLimit, plafond atteint).
@CompoundIndex(name = "ix_users_pending_created", def = "{'emailVerified': 1, 'createdAt': 1}")
// Story #146 : comptes à relire par la tâche des rappels (activés ET échéance passée ou absente).
@CompoundIndex(name = "ix_users_review_reminders_next", def = "{'reviewReminders': 1, 'reviewReminderNextAt': 1}")
public class User {

    @Id
    private String id;

    /** Email normalisé (trim + minuscules), unique. */
    @Indexed(unique = true, name = "uk_users_email")
    private String email;

    private String passwordHash;

    private Instant createdAt;

    /**
     * Email confirmé par le lien de vérification. {@code null} = compte créé avant la vérification
     * d'email (considéré comme vérifié) ; {@code false} = en attente de confirmation (connexion refusée).
     */
    @Indexed(name = "ix_users_email_verified")
    private Boolean emailVerified;

    private Instant emailVerifiedAt;

    /** SHA-256 (hex) du jeton de vérification en cours ; le jeton en clair n'est jamais stocké. */
    @Indexed(sparse = true, name = "ix_users_verification_token")
    private String verificationTokenHash;

    private Instant verificationExpiresAt;

    /** Date du dernier envoi d'email de vérification (délai minimal entre deux envois). */
    private Instant verificationSentAt;

    /** Dernier changement de mot de passe ({@code null} = jamais changé). */
    private Instant passwordChangedAt;

    /**
     * Version de la règle de mot de passe ({@code PasswordPolicy.VERSION}) que le mot de passe actuel respecte,
     * constatée à l'inscription, au changement de mot de passe ou à une connexion ; {@code null} = jamais vérifiée
     * (compte antérieur : la longueur d'un mot de passe ne se lit pas dans son hash BCrypt).
     */
    private Integer passwordPolicyVersion;

    /**
     * Dernier envoi de l'avis « un compte existe déjà » (tentative d'inscription avec l'email d'un compte
     * vérifié) : délai minimal entre deux avis.
     */
    private Instant accountNoticeSentAt;

    /** SHA-256 (hex) du jeton de réinitialisation du mot de passe en cours ; le jeton en clair n'est jamais stocké. */
    @Indexed(sparse = true, name = "ix_users_password_reset_token")
    private String passwordResetTokenHash;

    private Instant passwordResetExpiresAt;

    /** Dernier envoi d'un lien de réinitialisation (délai minimal entre deux envois). */
    private Instant passwordResetSentAt;

    /**
     * Fuseau horaire IANA de l'apprenant (story #94), qui définit son « jour » de révision des flashcards ; envoyé
     * par le navigateur (en-tête {@link LearnerTimeZones#HEADER}) et retenu à chaque révision. {@code null} =
     * fuseau par défaut de l'instance ({@code app.flashcards.day-zone}).
     */
    private String timeZone;

    /** Entrée en vigueur de {@link #timeZone} après un changement (story #99) ; {@code null} = depuis toujours. */
    private Instant timeZoneSince;

    /**
     * Fuseau déclaré par le navigateur, DIFFÉRENT du fuseau retenu, en attente (story #99) : il ne s'applique qu'à
     * partir de {@link #pendingTimeZoneAt} (début du jour suivant de l'ancien fuseau), voir
     * {@link LearnerTimeZones#decide}.
     */
    private String pendingTimeZone;

    private Instant pendingTimeZoneAt;

    /**
     * Compte de RECETTE créé et entretenu au démarrage d'après {@code ACCEPTANCE_ACCOUNT_EMAIL} (story #109,
     * {@code auth/AcceptanceAccount}) ; {@code null} = compte ordinaire, jamais modifié par ce mécanisme.
     */
    private Boolean acceptanceAccount;

    /**
     * Langue de l'INTERFACE choisie par l'apprenant (story #116) : {@code fr} ou {@code en} ({@link UserLocales}),
     * {@code null} = jamais choisie (le navigateur décide, puis le choix local est enregistré à la connexion).
     * Écrite seulement par {@link UserLocales#update} (mise à jour ciblée). Le contenu pédagogique reste en anglais.
     */
    private String locale;

    /**
     * Story #149 : thème de l'interface choisi par l'apprenant : {@code light}, {@code dark} ({@link UserThemes}),
     * {@code null} = suivre le système ({@code prefers-color-scheme}). Écrit SEULEMENT par {@link UserThemes#update}
     * ({@code $set}/{@code $unset} ciblé).
     */
    private String theme;

    /**
     * Story #32 : rappels de révision par email activés ({@code true}) ; {@code null}/{@code false} = désactivés
     * (choix par défaut). Écrits SEULEMENT par {@code reminder.ReviewReminderPreferences} (mises à jour ciblées).
     */
    // Story #146 : index ix_users_review_reminders_next (classe) ; l'ancien index épars n'est plus déclaré.
    private Boolean reviewReminders;

    /** Story #32 : heure locale (0..23, fuseau de l'apprenant) à partir de laquelle le rappel part ; null = 18. */
    private Integer reviewReminderHour;

    /** Story #32 : jour civil ({@code AAAA-MM-JJ}, fuseau de l'apprenant) du dernier rappel envoyé. */
    private String reviewReminderSentDay;

    /** Story #32 : instant du dernier rappel envoyé (intervalle minimal même si le fuseau change). */
    private Instant reviewReminderSentAt;

    /**
     * Story #146 : prochaine échéance de la tâche des rappels ({@code reminder.ReviewReminderPlan#nextCheck}) :
     * compte relu seulement à partir de cet instant ; null = à relire au prochain passage. Effacée quand les
     * préférences ou le fuseau changent ({@link #REVIEW_REMINDER_NEXT_AT}).
     */
    private Instant reviewReminderNextAt;

    /** Nom du champ {@link #reviewReminderNextAt} (effacé aussi par {@link LearnerTimeZones}). */
    public static final String REVIEW_REMINDER_NEXT_AT = "reviewReminderNextAt";

    protected User() {
    }

    public User(String email, String passwordHash, Instant createdAt) {
        this.email = email;
        this.passwordHash = passwordHash;
        this.createdAt = createdAt;
    }

    public String getId() {
        return id;
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public boolean isEmailVerified() {
        return !Boolean.FALSE.equals(emailVerified);
    }

    public Instant getEmailVerifiedAt() {
        return emailVerifiedAt;
    }

    public String getVerificationTokenHash() {
        return verificationTokenHash;
    }

    public Instant getVerificationExpiresAt() {
        return verificationExpiresAt;
    }

    public Instant getVerificationSentAt() {
        return verificationSentAt;
    }

    /** Compte en attente : nouveau jeton (haché) valable jusqu'à {@code expiresAt}. */
    public void requireVerification(String tokenHash, Instant sentAt, Instant expiresAt) {
        this.emailVerified = false;
        this.emailVerifiedAt = null;
        this.verificationTokenHash = tokenHash;
        this.verificationSentAt = sentAt;
        this.verificationExpiresAt = expiresAt;
    }

    /** Nouveau mot de passe (hash BCrypt). */
    public void changePassword(String passwordHash, Instant at) {
        this.passwordHash = passwordHash;
        this.passwordChangedAt = at;
    }

    public Instant getAccountNoticeSentAt() {
        return accountNoticeSentAt;
    }

    public void markAccountNoticeSent(Instant at) {
        this.accountNoticeSentAt = at;
    }

    public String getPasswordResetTokenHash() {
        return passwordResetTokenHash;
    }

    public Instant getPasswordResetExpiresAt() {
        return passwordResetExpiresAt;
    }

    public Instant getPasswordResetSentAt() {
        return passwordResetSentAt;
    }

    /** Nouveau lien de réinitialisation (jeton haché) valable jusqu'à {@code expiresAt} ; le précédent est périmé. */
    public void requirePasswordReset(String tokenHash, Instant sentAt, Instant expiresAt) {
        this.passwordResetTokenHash = tokenHash;
        this.passwordResetSentAt = sentAt;
        this.passwordResetExpiresAt = expiresAt;
    }

    /** Version de la règle de mot de passe vérifiée (0 = jamais vérifiée). */
    public int getPasswordPolicyVersion() {
        return passwordPolicyVersion == null ? 0 : passwordPolicyVersion;
    }

    /** Le mot de passe actuel respecte la règle de cette version (constaté sur le mot de passe en clair). */
    public void markPasswordPolicyChecked(int version) {
        this.passwordPolicyVersion = version;
    }

    public String getTimeZone() {
        return timeZone;
    }

    public Instant getTimeZoneSince() {
        return timeZoneSince;
    }

    public String getPendingTimeZone() {
        return pendingTimeZone;
    }

    public Instant getPendingTimeZoneAt() {
        return pendingTimeZoneAt;
    }

    public Instant getPasswordChangedAt() {
        return passwordChangedAt;
    }

    /** Email confirmé : le jeton est consommé (usage unique). */
    public void markEmailVerified(Instant at) {
        this.emailVerified = true;
        this.emailVerifiedAt = at;
        this.verificationTokenHash = null;
        this.verificationSentAt = null;
        this.verificationExpiresAt = null;
    }

    /**
     * Story #117 : préférences déclarées À L'INSCRIPTION, avant la première écriture du compte (langue {@code fr|en}
     * de l'interface, fuseau IANA du navigateur) : la langue du premier email (confirmation) est celle de
     * l'apprenant. Valeurs invalides ignorées. Ensuite, seules {@link UserLocales#update} et {@link LearnerTimeZones}
     * les modifient.
     */
    public void declareInitialPreferences(String locale, java.time.ZoneId zone) {
        if (UserLocales.isSupported(locale)) {
            this.locale = locale;
        }
        if (zone != null) {
            this.timeZone = zone.getId();
        }
    }

    public String getLocale() {
        return locale;
    }

    public String getTheme() {
        return theme;
    }

    public boolean isAcceptanceAccount() {
        return Boolean.TRUE.equals(acceptanceAccount);
    }

    /** Compte de recette (story #109) : actif d'emblée, email considéré comme vérifié par l'exploitant. */
    public void markAcceptanceAccount(Instant at) {
        this.acceptanceAccount = true;
        if (!isEmailVerified() || emailVerifiedAt == null) {
            markEmailVerified(at);
        }
    }

    public Boolean getReviewReminders() {
        return reviewReminders;
    }

    public Integer getReviewReminderHour() {
        return reviewReminderHour;
    }

    public String getReviewReminderSentDay() {
        return reviewReminderSentDay;
    }

    public Instant getReviewReminderSentAt() {
        return reviewReminderSentAt;
    }

    public Instant getReviewReminderNextAt() {
        return reviewReminderNextAt;
    }
}
