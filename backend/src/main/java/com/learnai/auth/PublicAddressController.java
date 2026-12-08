package com.learnai.auth;

import com.learnai.user.User;
import com.learnai.user.UserRepository;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Adresse publique des liens des emails (story #96, rôle ADMIN exigé) : voir {@link PublicAddress}. */
@RestController
@RequestMapping("/api/admin/public-url")
public class PublicAddressController {

    /** Corps de {@code PUT}. */
    public record PublicUrlRequest(String url) {
    }

    private final PublicAddress address;
    private final UserRepository users;

    public PublicAddressController(PublicAddress address, UserRepository users) {
        this.address = address;
        this.users = users;
    }

    @GetMapping
    public PublicAddress.View get() {
        return address.view();
    }

    @PutMapping
    public PublicAddress.View set(@AuthenticationPrincipal String userId, @RequestBody(required = false) PublicUrlRequest request) {
        String by = users.findById(userId).map(User::getEmail).orElse(userId);
        return address.set(request == null ? null : request.url(), by);
    }

    @DeleteMapping
    public PublicAddress.View reset() {
        return address.reset();
    }
}
