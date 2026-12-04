package com.learnai.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.learnai.support.Accounts;
import com.learnai.support.InMemoryMongo;
import com.learnai.support.RecordingMailer;
import com.learnai.support.Sessions;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Story #103 : gestion EN LIGNE des administrateurs : un propriétaire ({@code ADMIN_EMAILS}) accorde le rôle à un
 * compte existant, qui accède aussitôt à l'administration ; le rôle se retire, jamais celui d'un propriétaire ni le
 * sien ; un retrait fait sur une autre instance s'applique après le délai du cache.
 */
@SpringBootTest(properties = "app.admin.emails=owner@example.com")
@AutoConfigureMockMvc
class AdminRolesIntegrationTest {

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
    private AdminGrantRepository grants;

    @Autowired
    private AdminAccounts admins;

    private Cookie owner;
    private Cookie learner;

    @BeforeEach
    void setUp() throws Exception {
        users.deleteAll();
        grants.deleteAll();
        admins.clearCache();
        owner = Sessions.cookie(Sessions.token(Accounts.register(mvc, mailer, "owner@example.com", "secret123456")));
        learner = Sessions.cookie(Sessions.token(Accounts.register(mvc, mailer, "expert@example.com",
                "secret123456")));
    }

    private void grant(Cookie by, String email, int expected) throws Exception {
        mvc.perform(post("/api/admin/admins").cookie(by).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\"}")).andExpect(status().is(expected));
    }

    @Test
    void anOwnerGrantsTheRoleOnlineAndTheAccountGetsItAtOnce() throws Exception {
        mvc.perform(get("/api/admin/admins").cookie(learner)).andExpect(status().isForbidden());
        grant(learner, "expert@example.com", 403);

        mvc.perform(get("/api/admin/admins").cookie(owner)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].email").value("owner@example.com"))
                .andExpect(jsonPath("$[0].owner").value(true))
                .andExpect(jsonPath("$.length()").value(1));
        grant(owner, " Expert@Example.com ", 200);
        grant(owner, "expert@example.com", 200); // idempotent
        grant(owner, "nobody@example.com", 404);

        mvc.perform(get("/api/admin/admins").cookie(learner)).andExpect(status().isOk())
                .andExpect(jsonPath("$[1].email").value("expert@example.com"))
                .andExpect(jsonPath("$[1].owner").value(false))
                .andExpect(jsonPath("$[1].grantedBy").value("owner@example.com"));
        mvc.perform(get("/api/auth/me").cookie(learner)).andExpect(jsonPath("$.admin").value(true));
        assertThat(grants.count()).isEqualTo(1);
    }

    @Test
    void ownersAndOneselfCannotBeRemovedOnlineButGrantedAdministratorsCan() throws Exception {
        grant(owner, "expert@example.com", 200);
        mvc.perform(delete("/api/admin/admins/owner@example.com").cookie(learner)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(AdminRoleException.OWNER));
        mvc.perform(delete("/api/admin/admins/expert@example.com").cookie(learner)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(AdminRoleException.SELF));
        mvc.perform(delete("/api/admin/admins/expert@example.com").cookie(owner)).andExpect(status().isNoContent());
        mvc.perform(delete("/api/admin/admins/expert@example.com").cookie(owner)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value(AdminRoleException.NOT_ADMIN));
        // retiré => plus d'accès dès la requête suivante (même instance)
        mvc.perform(get("/api/admin/admins").cookie(learner)).andExpect(status().isForbidden());
        mvc.perform(get("/api/auth/me").cookie(learner)).andExpect(jsonPath("$.admin").value(false));
    }

    @Test
    void aRoleChangedByAnotherInstanceAppliesWhenTheCacheExpires() {
        com.learnai.support.MutableClock clock = new com.learnai.support.MutableClock(Instant.parse("2026-12-04T10:00:00Z"));
        AdminAccounts other = new AdminAccounts("owner@example.com", grants, users, clock,
                java.time.Duration.ofSeconds(10));
        assertThat(other.isAdmin("expert@example.com")).isFalse();
        grants.save(new AdminGrant("expert@example.com", "owner@example.com", clock.instant()));
        assertThat(other.isAdmin("expert@example.com")).isFalse(); // encore en cache
        clock.advance(java.time.Duration.ofSeconds(10));
        assertThat(other.isAdmin("expert@example.com")).isTrue();
        assertThat(other.isAdmin("OWNER@example.com")).isTrue();
        assertThat(AdminAccounts.none().isAdmin("owner@example.com")).isFalse();
    }
}
