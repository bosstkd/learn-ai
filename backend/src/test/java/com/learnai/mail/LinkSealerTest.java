package com.learnai.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class LinkSealerTest {

    private final LinkSealer sealer = LinkSealer.random();

    @Test
    void sealsWithARandomIvAndOpensOnlyWithTheSameKeyAndId() {
        String link = "https://x.org/verify-email?token=abc";
        String a = sealer.seal(link, "VERIFICATION|a@x.org");
        String b = sealer.seal(link, "VERIFICATION|a@x.org");
        assertThat(a).isNotEqualTo(b).doesNotContain("abc").matches("[A-Za-z0-9_-]+");
        assertThat(sealer.open(a, "VERIFICATION|a@x.org")).isEqualTo(link);

        assertThatThrownBy(() -> sealer.open(a, "VERIFICATION|b@x.org"))
                .isInstanceOf(LinkSealer.UnreadableLinkException.class);
        assertThatThrownBy(() -> LinkSealer.random().open(a, "VERIFICATION|a@x.org"))
                .isInstanceOf(LinkSealer.UnreadableLinkException.class);
        String tampered = (a.charAt(20) == 'A' ? 'B' : 'A') + "";
        assertThatThrownBy(() -> sealer.open(a.substring(0, 20) + tampered + a.substring(21), "VERIFICATION|a@x.org"))
                .isInstanceOf(LinkSealer.UnreadableLinkException.class);
        assertThatThrownBy(() -> sealer.open("!!", "x")).isInstanceOf(LinkSealer.UnreadableLinkException.class);
        assertThatThrownBy(() -> sealer.open(null, "x")).isInstanceOf(LinkSealer.UnreadableLinkException.class);
    }

    @Test
    void requiresA256BitKey() {
        assertThatThrownBy(() -> new LinkSealer(new byte[16])).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void operatorAlertsMaskTheRecipient() {
        assertThat(OperatorAlertEmail.mask("ada@example.com")).isEqualTo("a***@example.com");
        assertThat(OperatorAlertEmail.abandoned(EmailKind.VERIFICATION, "ada@example.com", 6, "SMTP down"))
                .contains("a***@example.com").doesNotContain("ada@").contains("6").contains("SMTP down");
    }
}
