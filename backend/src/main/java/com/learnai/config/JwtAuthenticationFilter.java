package com.learnai.config;

import com.learnai.auth.JwtService;
import com.learnai.auth.SessionCookies;
import com.learnai.auth.SessionService;
import com.learnai.user.AdminAccounts;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Authentifie la requête à partir du cookie HttpOnly {@link SessionCookies#NAME} (JWT signé, non
 * expiré, session de moins de 30 jours non révoquée par une déconnexion). Si le jeton commence à vieillir, un
 * jeton renouvelé est reposé dans le cookie (expiration glissante : 7 jours d'inactivité, sans dépasser la durée
 * maximale de la session) et sa date d'expiration est indiquée dans l'en-tête {@link SessionCookies#EXPIRES_HEADER}.
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    static final String LOGOUT_PATH = "/api/auth/logout";
    static final String LOGOUT_ALL_PATH = "/api/auth/logout-all";
    /** Pas de renouvellement sur les requêtes qui ferment la session (le cookie y est effacé). */
    private static final Set<String> NO_RENEWAL = Set.of(LOGOUT_PATH, LOGOUT_ALL_PATH);

    private final JwtService jwtService;
    private final SessionService sessionService;
    private final SessionCookies cookies;
    private final AdminAccounts admins;

    public JwtAuthenticationFilter(JwtService jwtService, SessionService sessionService, SessionCookies cookies) {
        this(jwtService, sessionService, cookies, AdminAccounts.none());
    }

    /** {@code admins} : comptes qui reçoivent le rôle administrateur (story #102). */
    public JwtAuthenticationFilter(JwtService jwtService, SessionService sessionService, SessionCookies cookies,
                                   AdminAccounts admins) {
        this.jwtService = jwtService;
        this.sessionService = sessionService;
        this.cookies = cookies;
        this.admins = admins;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String token = cookies.read(request);
        if (token != null) {
            jwtService.parse(token)
                    .filter(session -> !sessionService.isRevoked(session))
                    .ifPresent(session -> {
                        SecurityContextHolder.getContext().setAuthentication(
                                new UsernamePasswordAuthenticationToken(session.userId(), null,
                                        admins.isAdmin(session.email())
                                                ? List.of(new SimpleGrantedAuthority("ROLE_" + AdminAccounts.ROLE))
                                                : List.of()));
                        if (!NO_RENEWAL.contains(request.getRequestURI())) {
                            jwtService.renewIfStale(session)
                                    .ifPresent(renewed -> cookies.write(request, response, renewed));
                        }
                    });
        }
        chain.doFilter(request, response);
    }
}
