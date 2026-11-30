package com.learnai.config;

import com.learnai.auth.JwtService;
import com.learnai.auth.SessionCookies;
import com.learnai.auth.SessionService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Authentifie la requête à partir du cookie HttpOnly {@link SessionCookies#NAME} (JWT signé, non
 * expiré, session non révoquée par une déconnexion). Si le jeton commence à vieillir, un jeton
 * renouvelé est reposé dans le cookie (expiration glissante : 7 jours d'inactivité) et sa date
 * d'expiration est indiquée dans l'en-tête {@link SessionCookies#EXPIRES_HEADER}.
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    static final String LOGOUT_PATH = "/api/auth/logout";

    private final JwtService jwtService;
    private final SessionService sessionService;
    private final SessionCookies cookies;

    public JwtAuthenticationFilter(JwtService jwtService, SessionService sessionService, SessionCookies cookies) {
        this.jwtService = jwtService;
        this.sessionService = sessionService;
        this.cookies = cookies;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String token = cookies.read(request);
        if (token != null) {
            jwtService.parse(token)
                    .filter(session -> !sessionService.isRevoked(session.sessionId()))
                    .ifPresent(session -> {
                        SecurityContextHolder.getContext().setAuthentication(
                                new UsernamePasswordAuthenticationToken(session.userId(), null, List.of()));
                        if (!LOGOUT_PATH.equals(request.getRequestURI())) {
                            jwtService.renewIfStale(session)
                                    .ifPresent(renewed -> cookies.write(request, response, renewed));
                        }
                    });
        }
        chain.doFilter(request, response);
    }
}
