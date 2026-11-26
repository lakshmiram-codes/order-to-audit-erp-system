package com.factory.orderaudit;

import com.factory.orderaudit.config.StartupEnvValidator;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.*;

class StartupEnvValidatorTest {

    @Test
    void failsWithClearMessageWhenRequiredEnvVarsAreMissing() {
        MockEnvironment emptyEnv = new MockEnvironment();

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> StartupEnvValidator.validate(emptyEnv));

        String msg = ex.getMessage();
        assertTrue(msg.contains("SPRING_DATASOURCE_URL"));
        assertTrue(msg.contains("SPRING_DATASOURCE_USERNAME"));
        assertTrue(msg.contains("SPRING_DATASOURCE_PASSWORD"));
        assertTrue(msg.contains("JWT_SECRET"));
        assertTrue(msg.contains(".env.example"));
    }

    @Test
    void failsWhenDemoSeedingEnabledWithoutDemoPassword() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("spring.datasource.url", "jdbc:postgresql://localhost:5432/order_audit_db")
                .withProperty("spring.datasource.username", "order_audit_user")
                .withProperty("spring.datasource.password", "secret_db_pass")
                .withProperty("app.jwt.secret", "a-valid-32-plus-character-jwt-signing-secret")
                .withProperty("app.seed.demo-users", "true");

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> StartupEnvValidator.validate(env));
        assertTrue(ex.getMessage().contains("APP_DEMO_PASSWORD"));
    }

    @Test
    void passesWhenAllRequiredConfigIsPresent() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("spring.datasource.url", "jdbc:postgresql://localhost:5432/order_audit_db")
                .withProperty("spring.datasource.username", "order_audit_user")
                .withProperty("spring.datasource.password", "secret_db_pass")
                .withProperty("app.jwt.secret", "a-valid-32-plus-character-jwt-signing-secret")
                .withProperty("app.seed.demo-users", "false");

        assertDoesNotThrow(() -> StartupEnvValidator.validate(env));
    }
}
