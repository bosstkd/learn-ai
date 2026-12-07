package com.learnai.auth;

import com.learnai.user.UserLocales;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** Corps de {@code PATCH /api/me/locale} (story #116) : {@code fr} ou {@code en}, sinon 400 errors{locale}. */
public record LocaleRequest(
        @NotNull(message = LocaleRequest.MESSAGE)
        @Pattern(regexp = UserLocales.PATTERN, message = LocaleRequest.MESSAGE)
        String locale) {

    public static final String MESSAGE = "Choose fr or en.";
}
