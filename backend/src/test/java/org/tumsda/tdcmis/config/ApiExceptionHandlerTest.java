package org.tumsda.tdcmis.config;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ApiExceptionHandlerTest {
    @Test
    void responseStatusExceptionReturnsSafeProblemDetail() {
        ApiExceptionHandler handler = new ApiExceptionHandler();

        ResponseEntity<ProblemDetail> response = handler.handleResponseStatusException(
                new ResponseStatusException(HttpStatus.CONFLICT, "A ministry with that name already exists"));

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertEquals("A ministry with that name already exists", response.getBody().getDetail());
    }
}