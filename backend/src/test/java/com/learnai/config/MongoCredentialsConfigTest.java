package com.learnai.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.mongodb.MongoClientSettings;
import com.mongodb.MongoCredential;
import org.junit.jupiter.api.Test;

class MongoCredentialsConfigTest {

    private static MongoClientSettings settings(String user, String password, String authDb) {
        MongoClientSettings.Builder builder = MongoClientSettings.builder();
        new MongoCredentialsConfig().mongoCredentials(user, password, authDb).customize(builder);
        return builder.build();
    }

    @Test
    void withoutUsernameTheConnectionIsNotAuthenticated() {
        assertThat(settings("", "", "admin").getCredential()).isNull();
        assertThat(settings(null, null, null).getCredential()).isNull();
    }

    @Test
    void usernameAndPasswordFromTheEnvironmentAreSentToMongo() {
        MongoCredential credential = settings(" learnai ", "s3cret-pass", "admin").getCredential();
        assertThat(credential).isNotNull();
        assertThat(credential.getUserName()).isEqualTo("learnai");
        assertThat(credential.getSource()).isEqualTo("admin");
        assertThat(credential.getPassword()).containsExactly("s3cret-pass".toCharArray());
    }

    @Test
    void theAuthenticationDatabaseDefaultsToAdmin() {
        assertThat(settings("learnai", "pw", " ").getCredential().getSource()).isEqualTo("admin");
        assertThat(settings("learnai", "pw", "learnai").getCredential().getSource()).isEqualTo("learnai");
    }

    @Test
    void anIncompleteConfigurationRefusesToStart() {
        assertThatThrownBy(() -> MongoCredentialsConfig.credentialOf("learnai", "", "admin"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("MONGODB_PASSWORD");
        assertThatThrownBy(() -> MongoCredentialsConfig.credentialOf("", "pw", "admin"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("MONGODB_USERNAME");
    }
}
