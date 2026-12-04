package com.learnai.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class ApiExceptionHandlerTest {

    @Test
    void aConcurrentDuplicateKeyIsA409InsteadOfA500() {
        ResponseEntity<ApiError> response = new ApiExceptionHandler()
                .handleDuplicateKey(new DuplicateKeyException("E11000 duplicate key"));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody().message()).isEqualTo("Concurrent update, please retry.");
        assertThat(response.getBody().errors()).isEmpty();
    }
}
