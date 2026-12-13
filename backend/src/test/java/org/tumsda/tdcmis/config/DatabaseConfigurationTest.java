package org.tumsda.tdcmis.config;

import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class DatabaseConfigurationTest {
    @Test
    void configuresUtcForEveryDatabaseSession() {
        HikariDataSource dataSource = assertInstanceOf(HikariDataSource.class, new DatabaseConfiguration()
                .dataSource("jdbc:mysql://127.0.0.1:3306/test", "test", "test"));
        try (dataSource) {
            assertEquals("SET time_zone = '+00:00'", dataSource.getConnectionInitSql());
        }
    }
}
