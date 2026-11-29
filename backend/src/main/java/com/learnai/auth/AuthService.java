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
    private volatile String dummyHash;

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

    /**
     * Vérifie les identifiants et émet un JWT. Toute erreur (email inconnu, mot de passe faux)
     * produit la même exception, et un hash factice est vérifié quand l'email est inconnu
     * pour ne pas révéler son existence par le temps de réponse.
     */
    public AuthResponse login(LoginRequest request) {
        String password = request.password();
        if (password.getBytes(StandardCharsets.UTF_8).length > PasswordPolicy.MAX_BYTES) {
            throw new InvalidCredentialsException(); // jamais acceptable à l'inscription
        }
        User user = userRepository.findByEmail(normalizeEmail(request.email())).orElse(null);
        String hash = user != null ? user.getPasswordHash() : dummyHash();
        if (!passwordEncoder.matches(password, hash) || user == null) {
            throw new InvalidCredentialsException();
        }
        return toResponse(user);
    }

    private String dummyHash() {
        String hash = dummyHash;
        if (hash == null) {
            hash = passwordEncoder.encode("dummy-password-for-timing-1");
            dummyHash = hash;
        }
        return hash;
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
