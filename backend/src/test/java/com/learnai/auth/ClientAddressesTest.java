package com.learnai.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.learnai.support.MutableClock;
import jakarta.servlet.http.Cookie;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class ClientAddressesTest {

    private static final String SECRET = "s".repeat(40);
    private static final Clock CLOCK = Clock.systemUTC();
    private static final VisitorCookies VISITORS = visitors(Duration.ZERO, CLOCK);

    private static VisitorCookies visitors(Duration maturity, Clock clock) {
        return new VisitorCookies(new JwtService("k".repeat(32), Duration.ofDays(7), CLOCK),
                new SessionCookies("auto", "/", CLOCK), Duration.ofDays(365), maturity, clock);
    }

    private static MockHttpServletRequest request(String header) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("10.0.0.7");
        if (header != null) {
            request.addHeader(ClientAddresses.SHARED_HEADER, header);
        }
        return request;
    }

    @Test
    void theSharedAddressHeaderIsIgnoredUnlessTrusted() {
        ClientAddresses untrusted = new ClientAddresses(false, "", "", VISITORS, CLOCK);
        assertThat(untrusted.trustsSharedHeader()).isFalse();
        assertThat(untrusted.of(request(SECRET))).isEqualTo(new ClientAddress("10.0.0.7", false));
    }

    @Test
    void onlyTheSecretSharedWithNginxMarksAnAddressAsShared() {
        ClientAddresses trusted = new ClientAddresses(true, SECRET, "", VISITORS, CLOCK);
        assertThat(trusted.of(request(SECRET))).isEqualTo(new ClientAddress("10.0.0.7", true));
        // Ancienne valeur « 1 », valeur forgée, secret tronqué ou absent : adresse ordinaire.
        assertThat(trusted.of(request("1"))).isEqualTo(new ClientAddress("10.0.0.7", false));
        assertThat(trusted.of(request("x".repeat(40)))).isEqualTo(new ClientAddress("10.0.0.7", false));
        assertThat(trusted.of(request(SECRET.substring(1)))).isEqualTo(new ClientAddress("10.0.0.7", false));
        assertThat(trusted.of(request(null))).isEqualTo(new ClientAddress("10.0.0.7", false));
    }

    @Test
    void trustingTheHeaderWithoutASecretIsRefusedAtStartup() {
        assertThatThrownBy(() -> new ClientAddresses(true, "", "", VISITORS, CLOCK))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("SHARED_ADDRESS_SECRET");
        assertThatThrownBy(() -> new ClientAddresses(true, "too-short", "", VISITORS, CLOCK))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("32 to 256");
        assertThatThrownBy(() -> new ClientAddresses(true, "x".repeat(31) + "\"", "", VISITORS, CLOCK))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void theSecretFileIsGeneratedOnceReadableByTheNginxContainerOnlyThroughTheGroup(@TempDir Path dir)
            throws Exception {
        Path file = dir.resolve("proxy/shared-address-secret");
        String first = ClientAddresses.resolveSecret("", file.toString());
        assertThat(first).matches(ClientAddresses.SECRET);
        assertThat(ClientAddresses.resolveSecret(null, file.toString())).isEqualTo(first);
        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file))).isEqualTo("rw-r-----");
        // La variable SHARED_ADDRESS_SECRET l'emporte sur le fichier.
        assertThat(ClientAddresses.resolveSecret(SECRET, file.toString())).isEqualTo(SECRET);
    }

    @Test
    void behindASharedAddressEachBrowserHasItsOwnAddressKey() {
        ClientAddresses trusted = new ClientAddresses(true, SECRET, "", VISITORS, CLOCK);
        MockHttpServletResponse response = new MockHttpServletResponse();
        VISITORS.issue(request(null), response);
        String cookie = response.getCookie(VisitorCookies.COOKIE_NAME).getValue();
        String id = cookie.substring(0, cookie.indexOf('.'));

        MockHttpServletRequest withCookie = request(SECRET);
        withCookie.setCookies(new Cookie(VisitorCookies.COOKIE_NAME, cookie));
        ClientAddress browser = trusted.of(withCookie);
        assertThat(browser).isEqualTo(new ClientAddress("10.0.0.7", true, id));
        assertThat(browser.addressKey()).isEqualTo("10.0.0.7|v|" + id);

        // Cookie forgé (signature fausse) : compteur commun des requêtes sans cookie.
        MockHttpServletRequest forged = request(SECRET);
        forged.setCookies(new Cookie(VisitorCookies.COOKIE_NAME, id + ".forged"));
        assertThat(trusted.of(forged).addressKey()).isEqualTo("10.0.0.7|v|none");
        assertThat(trusted.of(request(SECRET)).addressKey()).isEqualTo("10.0.0.7|v|none");

        // Adresse ordinaire : le cookie n'est pas lu, la clé reste l'IP.
        MockHttpServletRequest direct = request(null);
        direct.setCookies(new Cookie(VisitorCookies.COOKIE_NAME, cookie));
        assertThat(trusted.of(direct).addressKey()).isEqualTo("10.0.0.7");
    }

    @Test
    void aFreshVisitorCookieSharesTheLimitOfNewVisitorsUntilItIsMature() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-04T10:00:00Z"));
        VisitorCookies visitors = visitors(Duration.ofMinutes(10), clock);
        ClientAddresses trusted = new ClientAddresses(true, SECRET, "", visitors, clock);
        MockHttpServletResponse response = new MockHttpServletResponse();
        visitors.issue(request(null), response);
        String cookie = response.getCookie(VisitorCookies.COOKIE_NAME).getValue();
        String id = cookie.substring(0, cookie.indexOf('.'));
        MockHttpServletRequest withCookie = request(SECRET);
        withCookie.setCookies(new Cookie(VisitorCookies.COOKIE_NAME, cookie));

        // Cookie neuf (nouveau visiteur, ou client qui jette ses cookies) : compteur commun des NOUVEAUX visiteurs
        // (story #105), distinct de celui des requêtes sans cookie.
        assertThat(trusted.of(withCookie)).isEqualTo(new ClientAddress("10.0.0.7", true, null, true));
        assertThat(trusted.of(withCookie).addressKey()).isEqualTo("10.0.0.7|v|new");
        assertThat(trusted.of(request(SECRET)).addressKey()).isEqualTo("10.0.0.7|v|none");
        assertThat(visitors.present(withCookie)).isPresent();
        clock.advance(Duration.ofMinutes(9));
        assertThat(trusted.of(withCookie).addressKey()).isEqualTo("10.0.0.7|v|new");
        // Mûr : sa propre limite.
        clock.advance(Duration.ofMinutes(1));
        assertThat(trusted.of(withCookie)).isEqualTo(new ClientAddress("10.0.0.7", true, id));
        assertThat(trusted.of(withCookie).addressKey()).isEqualTo("10.0.0.7|v|" + id);
        // Un visiteur reconnu n'est pas un nouveau visiteur.
        assertThatThrownBy(() -> new ClientAddress("10.0.0.7", true, id, true))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theIssueDateCannotBeForgedAndLegacyCookiesAreNoLongerRecognised() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-04T10:00:00Z"));
        VisitorCookies visitors = visitors(Duration.ofMinutes(10), clock);
        String id = "a".repeat(24);
        String genuine = visitors.value(id, clock.instant());
        // Date antidatée sans resigner : signature fausse.
        String backdated = id + "." + clock.instant().minusSeconds(3600).getEpochSecond()
                + genuine.substring(genuine.lastIndexOf('.'));
        assertThat(visitors.verify(backdated)).isEmpty();
        assertThat(visitors.verify(genuine)).contains(new VisitorCookies.Visitor(id, clock.instant()));
        // Ancien format id.HMAC : plus reconnu (sera remplacé).
        assertThat(visitors.verify(id + "." + genuine.substring(genuine.lastIndexOf('.') + 1))).isEmpty();
        assertThatThrownBy(() -> visitors(Duration.ofDays(400), clock)).isInstanceOf(IllegalStateException.class);
    }
}
