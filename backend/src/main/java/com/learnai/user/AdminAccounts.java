package com.learnai.user;

import com.learnai.error.ErrorCode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Rôle ADMINISTRATEUR. Deux sources :
 * <ul>
 *   <li>PROPRIÉTAIRES (story #102) : comptes désignés par l'exploitant ({@code ADMIN_EMAILS}, emails séparés par des
 *   virgules, normalisés comme à l'inscription) ; jamais retirables en ligne (personne ne peut verrouiller
 *   l'exploitant dehors) ;</li>
 *   <li>rôles ACCORDÉS en ligne (story #103) par un administrateur depuis l'écran « Admin » ({@link AdminGrant},
 *   collection {@code admin_grants}) : {@link #grant}/{@link #revoke}.</li>
 * </ul>
 * Le filtre JWT consulte {@link #isAdmin} à CHAQUE requête : les rôles accordés sont gardés en mémoire au plus
 * {@code ADMIN_ROLES_CACHE_TTL} (PT10S ; PT0S = relus à chaque requête) ; un changement fait sur cette instance s'y
 * applique aussitôt, sur les autres instances au plus après ce délai. Un administrateur reçoit l'autorité
 * {@link #ROLE}, exigée sur {@code /api/admin/**}.
 */
@Component
public class AdminAccounts {

    /** Autorité Spring Security (sans le préfixe {@code ROLE_} : {@code hasRole("ADMIN")}). */
    public static final String ROLE = "ADMIN";

    /** Administrateur listé sur l'écran « Admin » ({@code owner} = {@code ADMIN_EMAILS}, non retirable). */
    public record Admin(String email, boolean owner, String grantedBy, Instant grantedAt) {
    }

    private record Snapshot(Set<String> emails, Instant loadedAt) {
    }

    private final Set<String> owners;
    private final AdminGrantRepository grants;
    private final UserRepository users;
    private final Clock clock;
    private final Duration cacheTtl;
    private volatile Snapshot granted;

    /** Propriétaires seulement, sans rôle accordé (tests unitaires). */
    public AdminAccounts(String emails) {
        this(emails, null, null, Clock.systemUTC(), Duration.ZERO);
    }

    @Autowired
    public AdminAccounts(@Value("${app.admin.emails:}") String emails, AdminGrantRepository grants,
                         UserRepository users, Clock clock,
                         @Value("${app.admin.roles-cache-ttl:PT10S}") Duration cacheTtl) {
        if (cacheTtl.isNegative()) {
            throw new IllegalArgumentException("app.admin.roles-cache-ttl (ADMIN_ROLES_CACHE_TTL) must not be negative.");
        }
        this.owners = Arrays.stream(emails == null ? new String[0] : emails.split(","))
                .map(AdminAccounts::normalize).filter(e -> !e.isEmpty()).collect(Collectors.toUnmodifiableSet());
        this.grants = grants;
        this.users = users;
        this.clock = clock;
        this.cacheTtl = cacheTtl;
    }

    /** Aucun administrateur (tests unitaires). */
    public static AdminAccounts none() {
        return new AdminAccounts("");
    }

    public boolean isAdmin(String email) {
        if (email == null) {
            return false;
        }
        String normalized = normalize(email);
        return owners.contains(normalized) || grantedEmails().contains(normalized);
    }

    public boolean isOwner(String email) {
        return email != null && owners.contains(normalize(email));
    }

    /** Administrateurs : propriétaires puis rôles accordés, par email. */
    public List<Admin> list() {
        List<Admin> admins = new ArrayList<>(owners.stream().sorted().map(e -> new Admin(e, true, null, null))
                .toList());
        if (grants != null) {
            grants.findAll().stream().filter(g -> !owners.contains(g.email()))
                    .sorted(Comparator.comparing(AdminGrant::email))
                    .forEach(g -> admins.add(new Admin(g.email(), false, g.grantedBy(), g.grantedAt())));
        }
        return admins;
    }

    /**
     * Accorde le rôle au compte {@code email} (idempotent).
     *
     * @throws AdminRoleException 404 si aucun compte n'a cet email
     */
    public Admin grant(String email, String grantedBy) {
        String normalized = normalize(email == null ? "" : email);
        if (owners.contains(normalized)) {
            return new Admin(normalized, true, null, null);
        }
        if (grants == null || normalized.isEmpty() || users.findByEmail(normalized).isEmpty()) {
            throw new AdminRoleException(404, ErrorCode.ADMIN_NO_ACCOUNT);
        }
        AdminGrant grant = grants.findById(normalized)
                .orElseGet(() -> grants.save(new AdminGrant(normalized, grantedBy, clock.instant())));
        granted = null;
        return new Admin(grant.email(), false, grant.grantedBy(), grant.grantedAt());
    }

    /**
     * Retire le rôle accordé à {@code email}.
     *
     * @throws AdminRoleException 409 pour un propriétaire ou son propre rôle, 404 si ce n'est pas un administrateur
     */
    public void revoke(String email, String revokedBy) {
        String normalized = normalize(email == null ? "" : email);
        if (owners.contains(normalized)) {
            throw new AdminRoleException(409, ErrorCode.ADMIN_OWNER);
        }
        if (revokedBy != null && normalize(revokedBy).equals(normalized)) {
            throw new AdminRoleException(409, ErrorCode.ADMIN_SELF);
        }
        if (grants == null || !grants.existsById(normalized)) {
            throw new AdminRoleException(404, ErrorCode.ADMIN_NOT_ADMIN);
        }
        grants.deleteById(normalized);
        granted = null;
    }

    /** Vide le cache des rôles accordés (tests qui écrivent directement en base). */
    public void clearCache() {
        granted = null;
    }

    private Set<String> grantedEmails() {
        if (grants == null) {
            return Set.of();
        }
        Instant now = clock.instant();
        Snapshot current = granted;
        if (current == null || cacheTtl.isZero() || !now.isBefore(current.loadedAt().plus(cacheTtl))) {
            Set<String> emails = new HashSet<>();
            grants.findAll().forEach(g -> emails.add(g.email()));
            current = new Snapshot(Set.copyOf(emails), now);
            granted = current;
        }
        return current.emails();
    }

    public static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
