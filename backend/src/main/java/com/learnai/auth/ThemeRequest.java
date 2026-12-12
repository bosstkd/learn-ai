package com.learnai.auth;

import com.learnai.user.UserThemes;
import jakarta.validation.constraints.Pattern;

/**
 * Corps de {@code PATCH /api/me/theme} (story #149) : {@code light}, {@code dark} ou {@code null} (suivre le système),
 * sinon 400 errors{theme}.
 */
public record ThemeRequest(
        @Pattern(regexp = UserThemes.PATTERN, message = ThemeRequest.MESSAGE)
        String theme) {

    public static final String MESSAGE = "Choose light, dark or null.";
}
