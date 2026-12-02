package com.learnai.health;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.boot.actuate.health.Status;
import org.springframework.data.mongodb.core.MongoTemplate;

class MongoHealthConfigTest {

    private final MongoTemplate template = mock(MongoTemplate.class);
    private final HealthIndicator indicator = new MongoHealthConfig().mongoHealthIndicator(template);

    @Test
    void pingOkIsUp() {
        when(template.executeCommand(any(Document.class))).thenReturn(new Document("ok", 1.0));
        assertThat(indicator.health().getStatus()).isEqualTo(Status.UP);
    }

    @Test
    void unreachableMongoIsDown() {
        when(template.executeCommand(any(Document.class))).thenThrow(new IllegalStateException("timeout"));
        assertThat(indicator.health().getStatus()).isEqualTo(Status.DOWN);
    }
}
