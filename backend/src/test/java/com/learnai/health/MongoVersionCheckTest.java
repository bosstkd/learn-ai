package com.learnai.health;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class MongoVersionCheckTest {

    @Test
    void versionsBeforeMongo7AreReportedAsOutdated() {
        assertThat(MongoVersionCheck.isOutdated("4.4.29")).isTrue();
        assertThat(MongoVersionCheck.isOutdated("6.0.20")).isTrue();
        assertThat(MongoVersionCheck.isOutdated("7.0.14")).isFalse();
        assertThat(MongoVersionCheck.isOutdated("8.0.4")).isFalse();
        assertThat(MongoVersionCheck.isOutdated(null)).isTrue();
        assertThat(MongoVersionCheck.isOutdated("unknown")).isTrue();
    }
}
