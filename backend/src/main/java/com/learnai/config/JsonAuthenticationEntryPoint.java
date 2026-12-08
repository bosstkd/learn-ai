package com.learnai.config;

import com.learnai.error.ErrorCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.web.ApiError;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;

/** Réponse 401 au format {@link ApiError} pour toute route protégée appelée sans jeton valide. */
public class JsonAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private static final ApiError BODY = ApiError.of(ErrorCode.AUTHENTICATION_REQUIRED);
    private final ObjectMapper objectMapper;

    public JsonAuthenticationEntryPoint(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), BODY);
    }
}
