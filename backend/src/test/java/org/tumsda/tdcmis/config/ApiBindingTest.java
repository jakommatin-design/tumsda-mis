package org.tumsda.tdcmis.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ApiBindingTest {
    @Autowired
    private Environment environment;

    @Test
    void apiBindsToLoopbackByDefault() {
        assertEquals("127.0.0.1", environment.getProperty("server.address"));
    }
}