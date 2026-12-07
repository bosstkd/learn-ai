package com.learnai.config;

import com.learnai.error.ErrorCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnai.web.ApiError;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.csrf.CsrfException;

/**
 * Réponse 403 au format {@link ApiError}. Jeton CSRF absent ou faux : message {@link #CSRF_MESSAGE} et en-tête
 * {@link #CSRF_REJECTED_HEADER} (le front redemande un jeton puis rejoue la requête une fois).
 */
public class JsonAccessDeniedHandler implements AccessDeniedHandler {

    public static final String CSRF_MESSAGE = ErrorCode.CSRF_TOKEN_INVALID.message();
    public static final String CSRF_REJECTED_HEADER = "X-CSRF-Rejected";

    private final ObjectMapper objectMapper;

    public JsonAccessDeniedHandler(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException exception) throws IOException {
        boolean csrf = exception instanceof CsrfException;
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        if (csrf) {
            response.setHeader(CSRF_REJECTED_HEADER, "true");
        }
        objectMapper.writeValue(response.getOutputStream(),
                ApiError.of(csrf ? ErrorCode.CSRF_TOKEN_INVALID : ErrorCode.ACCESS_DENIED));
    }
}
