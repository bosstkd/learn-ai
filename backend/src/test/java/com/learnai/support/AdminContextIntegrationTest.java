package com.learnai.support;

import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Story #157 : contexte PARTAGÉ des tests d'administration dont les propriétaires sont {@code Admin@Example.com} et
 * {@code other@example.com} (voir {@link SharedContextIntegrationTest} : rétablir tout bean modifié).
 */
@SpringBootTest(properties = "app.admin.emails=" + AdminContextIntegrationTest.ADMIN_EMAILS)
@AutoConfigureMockMvc
public abstract class AdminContextIntegrationTest {

    public static final String ADMIN_EMAILS = "Admin@Example.com, other@example.com";

    @DynamicPropertySource
    static void sharedMongo(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }
}
