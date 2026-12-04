package com.learnai.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Pose le cookie visiteur ({@link VisitorCookies}) sur les réponses {@code /api/auth/**} d'une adresse PARTAGÉE
 * qui n'en présentent pas encore (le navigateur l'obtient dès le défi d'inscription ou le jeton CSRF, avant toute
 * inscription ou connexion). Rien n'est posé pour une adresse ordinaire.
 */
@Component
public class VisitorCookieFilter extends OncePerRequestFilter {

    private final ClientAddresses clientAddresses;
    private final VisitorCookies visitors;

    public VisitorCookieFilter(ClientAddresses clientAddresses, VisitorCookies visitors) {
        this.clientAddresses = clientAddresses;
        this.visitors = visitors;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !clientAddresses.trustsSharedHeader()
                || !request.getRequestURI().substring(request.getContextPath().length()).startsWith("/api/auth/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        ClientAddress address = clientAddresses.of(request);
        // Cookie valide mais pas encore mûr : on le garde (sinon il ne mûrirait jamais).
        if (address.shared() && address.visitor() == null && visitors.present(request).isEmpty()) {
            visitors.issue(request, response);
        }
        chain.doFilter(request, response);
    }
}
