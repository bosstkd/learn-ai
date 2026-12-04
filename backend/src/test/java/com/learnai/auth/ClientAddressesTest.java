package com.learnai.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.servlet.http.Cookie;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class ClientAddressesTest {

    private static final String SECRET = "s".repeat(40);
    private static final Clock CLOCK = Clock.systemUTC();
    private static final VisitorCookies VISITORS = new VisitorCookies(
            new JwtService("k".repeat(32), Duration.ofDays(7), CLOCK), new SessionCookies("auto", "/", CLOCK),
            Duration.ofDays(365));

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
}
