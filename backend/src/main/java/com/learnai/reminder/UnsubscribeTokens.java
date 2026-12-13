package com.learnai.reminder;

import com.learnai.auth.JwtService;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import java.util.Optional;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Story #146 : jeton SIGNÉ du lien de désinscription en un clic des rappels de révision : {@code <userId>.<HMAC>}
 * (HMAC-SHA256 tronqué à 16 octets, base64url, clé {@link JwtService#derivedKey}({@value #KEY_PURPOSE})). Sans
 * expiration (un email ancien doit encore permettre de se désabonner) ; il ne permet QUE de désactiver les rappels
 * du compte. Aucun état stocké : toute instance le vérifie.
 */
@Component
public class UnsubscribeTokens {

    static final String KEY_PURPOSE = "review-reminder-unsubscribe";
    private static final int MAC_BYTES = 16;
    private static final int MAX_LENGTH = 200;

    private final byte[] key;

    @Autowired
    public UnsubscribeTokens(JwtService jwtService) {
        this(jwtService.derivedKey(KEY_PURPOSE));
    }

    UnsubscribeTokens(byte[] key) {
        this.key = key.clone();
    }

    /** Jeton du compte {@code userId}. */
    public String issue(String userId) {
        return userId + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(mac(userId));
    }

    /** Compte désigné par un jeton authentique ; vide si absent, malformé ou mal signé. */
    public Optional<String> verify(String token) {
        if (token == null || token.length() > MAX_LENGTH) {
            return Optional.empty();
        }
        int dot = token.lastIndexOf('.');
        if (dot <= 0 || dot == token.length() - 1) {
            return Optional.empty();
        }
        String userId = token.substring(0, dot);
        byte[] given;
        try {
            given = Base64.getUrlDecoder().decode(token.substring(dot + 1));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        return MessageDigest.isEqual(given, mac(userId)) ? Optional.of(userId) : Optional.empty();
    }

    private byte[] mac(String userId) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return Arrays.copyOf(mac.doFinal(("unsubscribe|" + userId).getBytes(StandardCharsets.UTF_8)), MAC_BYTES);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
