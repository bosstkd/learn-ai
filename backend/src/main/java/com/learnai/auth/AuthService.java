package com.learnai.auth;

import com.learnai.user.User;
import com.learnai.user.UserRepository;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final Clock clock;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder,
                       JwtService jwtService, Clock clock) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.clock = clock;
    }

    public AuthResponse register(RegisterRequest request) {
        String email = normalizeEmail(request.email());
        if (request.password().getBytes(StandardCharsets.UTF_8).length > PasswordPolicy.MAX_BYTES) {
            throw new InvalidPasswordException("Password is too long.");
        }
        if (userRepository.existsByEmail(email)) {
            throw new EmailAlreadyUsedException();
        }
        User saved;
        try {
            saved = userRepository.save(
                    new User(email, passwordEncoder.encode(request.password()), Instant.now(clock)));
        } catch (DuplicateKeyException e) {
            // Inscription concurrente : l'index unique fait foi.
            throw new EmailAlreadyUsedException();
        }
        return toResponse(saved);
    }

    public AuthResponse.UserView currentUser(String userId) {
        return userRepository.findById(userId)
                .map(u -> new AuthResponse.UserView(u.getId(), u.getEmail()))
                .orElse(null);
    }

    private AuthResponse toResponse(User user) {
        return new AuthResponse(jwtService.generate(user.getId(), user.getEmail()),
                new AuthResponse.UserView(user.getId(), user.getEmail()));
    }

    static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
