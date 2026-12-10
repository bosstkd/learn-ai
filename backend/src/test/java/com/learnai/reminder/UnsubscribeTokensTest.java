package com.learnai.reminder;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** Story #146 : jeton signé du lien de désinscription en un clic. */
class UnsubscribeTokensTest {

    private final UnsubscribeTokens tokens = new UnsubscribeTokens("key-one".getBytes(StandardCharsets.UTF_8));

    @Test
    void aTokenDesignatesItsAccount() {
        String token = tokens.issue("64b0c0ffee");
        assertThat(token).startsWith("64b0c0ffee.").doesNotContain("=").doesNotContain("+").doesNotContain("/");
        assertThat(tokens.verify(token)).contains("64b0c0ffee");
    }

    @Test
    void forgedAlteredOrMalformedTokensAreRefused() {
        String token = tokens.issue("64b0c0ffee");
        assertThat(tokens.verify("64b0c0fffe" + token.substring(token.indexOf('.')))).isEmpty();
        assertThat(tokens.verify(token.substring(0, token.length() - 2) + "AA")).isEmpty();
        assertThat(tokens.verify(new UnsubscribeTokens("key-two".getBytes(StandardCharsets.UTF_8))
                .issue("64b0c0ffee"))).isEmpty();
        assertThat(tokens.verify(null)).isEmpty();
        assertThat(tokens.verify("")).isEmpty();
        assertThat(tokens.verify("no-dot")).isEmpty();
        assertThat(tokens.verify(".abc")).isEmpty();
        assertThat(tokens.verify("id.")).isEmpty();
        assertThat(tokens.verify("id.***")).isEmpty();
        assertThat(tokens.verify("x".repeat(500))).isEmpty();
    }
}
