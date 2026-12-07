package com.learnai.error;

/**
 * Message de SUCCÈS renvoyé par l'API (story #117) : {@code code} stable ({@link SuccessCode}, traduit par le front
 * via {@code success.<code>}) + message anglais de secours.
 */
public record ApiMessage(String code, String message) {

    public static ApiMessage of(SuccessCode code) {
        return new ApiMessage(code.name(), code.message());
    }
}
