package com.learnai.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** Création de comptes dans les tests d'intégration : inscription puis clic sur le lien de vérification. */
public final class Accounts {

    private static final ObjectMapper JSON = new ObjectMapper();

    private Accounts() {
    }

    /** Inscrit (201, compte inactif) sans confirmer l'email. */
    public static MvcResult registerUnverified(MockMvc mvc, String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(JSON.writeValueAsString(Map.of("email", email, "password", password))))
                .andExpect(status().isCreated())
                .andReturn();
    }

    /** Confirme l'email via le dernier lien reçu ; la réponse porte {user, expiresAt} et le cookie de session. */
    public static MvcResult verify(MockMvc mvc, RecordingMailer mailer, String email) throws Exception {
        String normalized = email.trim().toLowerCase();
        String token = mailer.last(normalized)
                .orElseThrow(() -> new AssertionError("no verification email sent to " + normalized))
                .token();
        return mvc.perform(post("/api/auth/verify-email").contentType(MediaType.APPLICATION_JSON)
                        .content(JSON.writeValueAsString(Map.of("token", token))))
                .andExpect(status().isOk())
                .andReturn();
    }

    /** Inscrit et confirme l'email : compte actif, session ouverte (cookie dans la réponse). */
    public static MvcResult register(MockMvc mvc, RecordingMailer mailer, String email, String password)
            throws Exception {
        registerUnverified(mvc, email, password);
        return verify(mvc, mailer, email);
    }
}
