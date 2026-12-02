package com.learnai.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.learnai.mail.VerificationMailer;
import com.learnai.user.User;
import com.learnai.user.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class EmailVerificationServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");

    private final UserRepository repo = mock(UserRepository.class);
    private final List<String> links = new ArrayList<>();
    private final List<String> notices = new ArrayList<>();
    private final VerificationMailer mailer = new VerificationMailer() {
        @Override
        public void sendVerification(String to, String link) {
            links.add(link);
        }

        @Override
        public void sendAccountExists(String to, String signInLink) {
            notices.add(signInLink);
        }
    };

    private EmailVerificationService service(String publicUrl) {
        when(repo.save(any(User.class))).thenAnswer(i -> i.getArgument(0));
        return new EmailVerificationService(repo, mailer, Clock.fixed(NOW, ZoneOffset.UTC),
                Duration.ofDays(1), Duration.ofMinutes(1), publicUrl);
    }

    @Test
    void absolutePublicUrlIsUsedAsIs() {
        User user = new User("ada@example.com", "hash", NOW);

        assertThat(service("https://learn.example.org/test/learn-ai").start(user)).isTrue();

        assertThat(links).singleElement().asString()
                .startsWith("https://learn.example.org/test/learn-ai/verify-email?token=");
        assertThat(user.isEmailVerified()).isFalse();
        assertThat(user.getVerificationExpiresAt()).isEqualTo(NOW.plus(Duration.ofDays(1)));
        assertThat(user.getVerificationSentAt()).isEqualTo(NOW);
    }

    @Test
    void tokenIsValidUntilItsExpiry() {
        EmailVerificationService service = service("https://x.org/");
        User user = new User("ada@example.com", "hash", NOW);
        user.requireVerification(EmailVerificationService.hash("tok"), NOW, NOW.plusSeconds(1));
        when(repo.findByVerificationTokenHash(EmailVerificationService.hash("tok"))).thenReturn(Optional.of(user));

        assertThat(service.confirm("tok").isEmailVerified()).isTrue();
        assertThat(user.getEmailVerifiedAt()).isEqualTo(NOW);
    }

    @Test
    void tokenExpiringNowIsRejected() {
        EmailVerificationService service = service("https://x.org/");
        User user = new User("ada@example.com", "hash", NOW);
        user.requireVerification(EmailVerificationService.hash("tok"), NOW.minusSeconds(60), NOW);
        when(repo.findByVerificationTokenHash(EmailVerificationService.hash("tok"))).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> service.confirm("tok")).isInstanceOf(InvalidVerificationTokenException.class);
        assertThatThrownBy(() -> service.confirm(null)).isInstanceOf(InvalidVerificationTokenException.class);
        assertThat(user.isEmailVerified()).isFalse();
    }

    @Test
    void existingVerifiedAccountGetsOneSignInNoticePerCooldown() {
        EmailVerificationService service = service("https://x.org/app");
        User user = new User("ada@example.com", "hash", NOW);

        assertThat(service.notifyExistingAccount(user)).isTrue();
        assertThat(service.notifyExistingAccount(user)).as("délai minimal : pas de second avis").isTrue();

        assertThat(notices).containsExactly("https://x.org/app/login");
        assertThat(links).isEmpty();
        assertThat(user.getAccountNoticeSentAt()).isEqualTo(NOW);
        assertThat(user.isEmailVerified()).isTrue();
    }

    @Test
    void existingUnverifiedAccountGetsANewLinkOnlyAfterTheCooldown() {
        EmailVerificationService service = service("https://x.org/");
        User user = new User("ada@example.com", "hash", NOW);
        user.requireVerification("old", NOW.minusSeconds(30), NOW.plusSeconds(60));
        assertThat(service.notifyExistingAccount(user)).isTrue();
        assertThat(links).isEmpty();

        user.requireVerification("old", NOW.minusSeconds(120), NOW.plusSeconds(60));
        assertThat(service.notifyExistingAccount(user)).isTrue();
        assertThat(links).singleElement().asString().startsWith("https://x.org/verify-email?token=");
        assertThat(notices).isEmpty();
    }

    @Test
    void tokensAreRandomAndUrlSafe() {
        String a = EmailVerificationService.newToken();
        String b = EmailVerificationService.newToken();
        assertThat(a).isNotEqualTo(b).matches("[A-Za-z0-9_-]{43}");
        assertThat(EmailVerificationService.hash(a)).hasSize(64).isNotEqualTo(a);
    }

    @Test
    void publicUrlIsNormalizedWithTrailingSlash() {
        assertThat(EmailVerificationService.normalizeBase("")).isEqualTo("/");
        assertThat(EmailVerificationService.normalizeBase(" /test/learn-ai ")).isEqualTo("/test/learn-ai/");
        assertThat(EmailVerificationService.normalizeBase("https://a.fr/")).isEqualTo("https://a.fr/");
    }

    @Test
    void invalidTtlIsRefusedAtStartup() {
        assertThatThrownBy(() -> new EmailVerificationService(repo, mailer, Clock.systemUTC(),
                Duration.ZERO, Duration.ofMinutes(1), "/")).isInstanceOf(IllegalStateException.class);
    }
}
