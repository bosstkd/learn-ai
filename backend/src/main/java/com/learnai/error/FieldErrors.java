package com.learnai.error;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Erreurs par champ codées (story #117) : pour chaque champ, le message anglais ({@code errors}, inchangé pour les
 * clients existants), le code ({@code fieldCodes}) et ses paramètres ({@code fieldParams}). Ordre d'insertion.
 */
public final class FieldErrors {

    private static final FieldErrors NONE = new FieldErrors();

    private final Map<String, String> messages = new LinkedHashMap<>();
    private final Map<String, String> codes = new LinkedHashMap<>();
    private final Map<String, Map<String, Object>> params = new LinkedHashMap<>();

    public static FieldErrors none() {
        return NONE;
    }

    public static FieldErrors of(String field, ErrorCode code) {
        return new FieldErrors().put(field, code);
    }

    public static FieldErrors of(String field, ErrorCode code, Map<String, ?> params) {
        return new FieldErrors().put(field, code, params);
    }

    public FieldErrors put(String field, ErrorCode code) {
        return put(field, code, Map.of());
    }

    public FieldErrors put(String field, ErrorCode code, Map<String, ?> values) {
        if (this == NONE) {
            throw new UnsupportedOperationException("FieldErrors.none() is immutable");
        }
        messages.put(field, code.format(values));
        codes.put(field, code.name());
        if (values == null || values.isEmpty()) {
            params.remove(field);
        } else {
            params.put(field, Map.copyOf(values));
        }
        return this;
    }

    public FieldErrors putIfAbsent(String field, ErrorCode code) {
        return messages.containsKey(field) ? this : put(field, code);
    }

    public boolean has(String field) {
        return messages.containsKey(field);
    }

    public boolean isEmpty() {
        return messages.isEmpty();
    }

    /** Messages anglais par champ (format historique {@code errors}). */
    public Map<String, String> messages() {
        return Collections.unmodifiableMap(messages);
    }

    public Map<String, String> codes() {
        return Collections.unmodifiableMap(codes);
    }

    public Map<String, Map<String, Object>> params() {
        return Collections.unmodifiableMap(params);
    }
}
