package com.learnai.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class ClientAddressesTest {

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
        ClientAddresses untrusted = new ClientAddresses(false, Clock.systemUTC());
        assertThat(untrusted.of(request("1"))).isEqualTo(new ClientAddress("10.0.0.7", false));

        ClientAddresses trusted = new ClientAddresses(true, Clock.systemUTC());
        assertThat(trusted.of(request("1"))).isEqualTo(new ClientAddress("10.0.0.7", true));
        assertThat(trusted.of(request("0"))).isEqualTo(new ClientAddress("10.0.0.7", false));
        assertThat(trusted.of(request(null))).isEqualTo(new ClientAddress("10.0.0.7", false));
    }
}
