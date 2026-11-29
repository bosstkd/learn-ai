package com.learnai.config;

import com.learnai.auth.JwtService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Authentifie la requête à partir de l'en-tête « Authorization: Bearer &lt;jwt&gt; ».
 * Si le jeton commence à vieillir, un jeton renouvelé est renvoyé dans l'en-tête
 * {@value #RENEWED_TOKEN_HEADER} (expiration glissante : 7 jours d'inactivité).
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    public static final String RENEWED_TOKEN_HEADER = "X-Auth-Token";

    private final JwtService jwtService;

    public JwtAuthenticationFilter(JwtService jwtService) {
        this.jwtService = jwtService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.startsWith("Bearer ")) {
            jwtService.parse(header.substring(7)).ifPresent(session -> {
                SecurityContextHolder.getContext().setAuthentication(
                        new UsernamePasswordAuthenticationToken(session.userId(), null, List.of()));
                jwtService.renewIfStale(session)
                        .ifPresent(token -> response.setHeader(RENEWED_TOKEN_HEADER, token));
            });
        }
        chain.doFilter(request, response);
    }
}
