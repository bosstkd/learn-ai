package com.learnai.support;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcBuilderCustomizer;
import org.springframework.stereotype.Component;
import org.springframework.test.web.servlet.setup.ConfigurableMockMvcBuilder;

/**
 * Le MockMvc auto-configuré de TOUS les tests d'intégration joint un jeton CSRF valide à chaque requête (détecté
 * par le scan, comme {@link RecordingMailer}). Le contrôle CSRF lui-même est testé avec un MockMvc construit sans
 * ce réglage ({@code CsrfProtectionIntegrationTest}).
 */
@Component
public class CsrfMockMvc implements MockMvcBuilderCustomizer {

    @Override
    public void customize(ConfigurableMockMvcBuilder<?> builder) {
        builder.defaultRequest(get("/").with(csrf()));
    }
}
