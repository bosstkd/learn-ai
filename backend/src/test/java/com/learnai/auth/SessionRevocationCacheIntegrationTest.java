package com.learnai.auth;

import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import com.learnai.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

/** Le filtre JWT ne lit plus {@code revoked_sessions} à chaque requête authentifiée (cache, PT30S par défaut). */
@SpringBootTest
@AutoConfigureMockMvc
class SessionRevocationCacheIntegrationTest {

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        InMemoryMongo.register(registry);
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private RecordingMailer mailer;

    @Autowired
    private UserRepository users;

    @Autowired
    private SessionService sessions;

    @MockitoSpyBean
    private RevokedSessionRepository revoked;

    private String token;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        revoked.deleteAll();
        sessions.clearCache();
        token = Sessions.token(Accounts.register(mvc, mailer, "ada@example.com", "secret123456"));
        clearInvocations(revoked);
    }

    @Test
    void consecutiveAuthenticatedRequestsQueryTheRevocationListOnce() throws Exception {
        for (int i = 0; i < 5; i++) {
            mvc.perform(get("/api/auth/me").cookie(Sessions.cookie(token))).andExpect(status().isOk());
        }
        verify(revoked, times(1)).findAllById(anyIterable());
    }

    @Test
    void logoutIsStillEffectiveImmediately() throws Exception {
        mvc.perform(get("/api/auth/me").cookie(Sessions.cookie(token))).andExpect(status().isOk());
        mvc.perform(post("/api/auth/logout").cookie(Sessions.cookie(token))).andExpect(status().isNoContent());

        mvc.perform(get("/api/auth/me").cookie(Sessions.cookie(token))).andExpect(status().isUnauthorized());
        verify(revoked, times(1)).findAllById(anyIterable());
    }

    @Test
    void logoutEverywhereIsStillEffectiveImmediately() throws Exception {
        mvc.perform(get("/api/auth/me").cookie(Sessions.cookie(token))).andExpect(status().isOk());
        mvc.perform(post("/api/auth/logout-all").cookie(Sessions.cookie(token))).andExpect(status().isNoContent());

        clearInvocations(revoked);
        mvc.perform(get("/api/auth/me").cookie(Sessions.cookie(token))).andExpect(status().isUnauthorized());
        verify(revoked, never()).findAllById(anyIterable());
    }
}
