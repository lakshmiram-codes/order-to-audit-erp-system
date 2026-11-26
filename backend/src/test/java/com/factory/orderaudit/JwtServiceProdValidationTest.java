package com.factory.orderaudit;

import com.factory.orderaudit.config.AppProperties;
import com.factory.orderaudit.security.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.*;

class JwtServiceProdValidationTest {

    @Test
    void rejectsPlaceholderOrMissingSecretInProdProfile() {
        MockEnvironment prodEnv = new MockEnvironment().withProperty("spring.profiles.active", "prod");
        prodEnv.setActiveProfiles("prod");

        AppProperties missingProps = new AppProperties();
        missingProps.getJwt().setSecret("");
        assertThrows(IllegalStateException.class, () -> new JwtService(missingProps, prodEnv));

        AppProperties devSecretProps = new AppProperties();
        devSecretProps.getJwt().setSecret("dev-only-change-in-production-order-audit-secret-key-2026-nit-trichy");
        assertThrows(IllegalStateException.class, () -> new JwtService(devSecretProps, prodEnv));

        AppProperties secureProps = new AppProperties();
        secureProps.getJwt().setSecret("prod-9f8e7d6c5b4a32109876543210abcdef123456");
        assertDoesNotThrow(() -> new JwtService(secureProps, prodEnv));
    }
}
