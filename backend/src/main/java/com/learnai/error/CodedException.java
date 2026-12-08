package com.learnai.error;

import java.util.Map;

/**
 * Exception MÉTIER portant un {@link ErrorCode} (story #117) : le message anglais est celui du code (paramètres
 * remplacés) ; jamais de texte littéral à la levée. {@code ApiExceptionHandler} renvoie code, paramètres et erreurs
 * de champ codées ({@link FieldErrors}).
 */
public abstract class CodedException extends RuntimeException {

    private final ErrorCode code;
    private final transient Map<String, Object> params;
    private final transient FieldErrors fieldErrors;

    protected CodedException(ErrorCode code) {
        this(code, Map.of(), FieldErrors.none());
    }

    protected CodedException(ErrorCode code, FieldErrors fieldErrors) {
        this(code, Map.of(), fieldErrors);
    }

    protected CodedException(ErrorCode code, Map<String, ?> params) {
        this(code, params, FieldErrors.none());
    }

    protected CodedException(ErrorCode code, Map<String, ?> params, FieldErrors fieldErrors) {
        this(code, params, fieldErrors, code.format(params));
    }

    /** {@code message} : texte anglais exact quand le modèle ne suffit pas (pluriel…). */
    protected CodedException(ErrorCode code, Map<String, ?> params, FieldErrors fieldErrors, String message) {
        super(message);
        this.code = code;
        this.params = params == null ? Map.of() : Map.copyOf(params);
        this.fieldErrors = fieldErrors == null ? FieldErrors.none() : fieldErrors;
    }

    public ErrorCode code() {
        return code;
    }

    public Map<String, Object> params() {
        return params;
    }

    public FieldErrors fieldErrors() {
        return fieldErrors;
    }
}
