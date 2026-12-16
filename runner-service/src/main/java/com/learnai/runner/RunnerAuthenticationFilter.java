package com.learnai.runner;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Story #254 : refuse (401 {@code {"status":"UNAUTHORIZED"}}) toute demande sans le bon jeton, sauf la santé
 * ({@code GET /api/health}, utilisée par le HEALTHCHECK Docker et le contrôle de démarrage).
 */
@Component
public class RunnerAuthenticationFilter extends OncePerRequestFilter {
    private final RunnerAuthentication authentication;

    public RunnerAuthenticationFilter(RunnerAuthentication authentication) {
        this.authentication = authentication;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return "GET".equals(request.getMethod()) && "/api/health".equals(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (authentication.accepts(request.getHeader(RunnerAuthentication.HEADER))) {
            chain.doFilter(request, response);
            return;
        }
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json");
        response.getOutputStream().write("{\"status\":\"UNAUTHORIZED\",\"message\":\"Missing or wrong runner token.\"}"
                .getBytes(StandardCharsets.UTF_8));
    }
}
