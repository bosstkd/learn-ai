package com.learnai.i18n;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Optional;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/**
 * Ajoute le rapport de langue ({@link ContentLocale.Report}) aux réponses JSON qui ont servi du contenu
 * (story #128) : propriété {@code localization} d'un objet ; en-têtes {@code Content-Language} (langue demandée) et
 * {@code X-Content-Fallback} (true/false) dans tous les cas (tableaux compris).
 */
@ControllerAdvice
public class LocalizationResponseAdvice implements ResponseBodyAdvice<Object> {

    public static final String FALLBACK_HEADER = "X-Content-Fallback";
    public static final String PROPERTY = "localization";

    private final ObjectMapper mapper;

    public LocalizationResponseAdvice(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return MappingJackson2HttpMessageConverter.class.isAssignableFrom(converterType);
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType contentType,
                                  Class<? extends HttpMessageConverter<?>> converterType, ServerHttpRequest request,
                                  ServerHttpResponse response) {
        Optional<ContentLocale.Report> report = ContentLocale.report();
        if (report.isEmpty() || body == null) {
            return body;
        }
        HttpHeaders headers = response.getHeaders();
        headers.set(HttpHeaders.CONTENT_LANGUAGE, report.get().language());
        headers.set(FALLBACK_HEADER, String.valueOf(report.get().fallback()));
        JsonNode tree = mapper.valueToTree(body);
        if (tree instanceof ObjectNode object && !object.has(PROPERTY)) {
            object.set(PROPERTY, mapper.valueToTree(report.get()));
            return object;
        }
        return body;
    }
}
