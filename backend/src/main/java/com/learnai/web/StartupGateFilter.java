package com.learnai.web;

import com.learnai.error.ErrorCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Ferme l'API tant que l'application n'est pas prête : Tomcat écoute avant l'exécution des tâches de
 * démarrage (ApplicationRunner : migrations, chargement de la roadmap et des cours…). Jusqu'à l'état
 * {@link ReadinessState#ACCEPTING_TRAFFIC} (publié par Spring Boot après le dernier runner), toute requête
 * {@code /api/**} (santé comprise) reçoit 503 {@link #MESSAGE} + {@code Retry-After} : une donnée pas encore
 * migrée ne peut plus provoquer d'erreur 500, et le contrôle de santé Docker reste rouge jusque-là.
 * Placé avant Spring Security (ordre le plus prioritaire).
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class StartupGateFilter extends OncePerRequestFilter {

    public static final String MESSAGE = ErrorCode.SERVICE_STARTING.message();
    public static final String RETRY_AFTER_SECONDS = "5";

    private final ApplicationAvailability availability;
    private final ObjectMapper objectMapper;

    public StartupGateFilter(ApplicationAvailability availability, ObjectMapper objectMapper) {
        this.availability = availability;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return !path.startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (availability.getReadinessState() == ReadinessState.ACCEPTING_TRAFFIC) {
            chain.doFilter(request, response);
            return;
        }
        response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
        response.setHeader(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        objectMapper.writeValue(response.getOutputStream(), ApiError.of(ErrorCode.SERVICE_STARTING));
    }
}
