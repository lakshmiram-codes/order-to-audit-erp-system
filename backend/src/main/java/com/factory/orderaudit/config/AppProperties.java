package com.factory.orderaudit.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.util.List;

@Getter
@Setter
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private Jwt jwt = new Jwt();
    private Factory factory = new Factory();
    private Seed seed = new Seed();
    private Cors cors = new Cors();
    private LoginRateLimit loginRateLimit = new LoginRateLimit();

    @Getter
    @Setter
    public static class LoginRateLimit {
        private boolean enabled = true;
        private int maxAttempts = 5;
        private long windowSeconds = 300L;
        private long cooldownSeconds = 60L;
    }

    @Getter
    @Setter
    public static class Jwt {
        private String secret;
        private long expirationMs = 86400000L;
    }

    @Getter
    @Setter
    public static class Factory {
        private String name = "Cauvery Traditional Snacks Pvt. Ltd.";
        private String gstin = "33AABCC1234F1Z5";
        private String state = "Tamil Nadu";
        private String stateCode = "33";
        private String address = "Plot 14, SIDCO Industrial Estate, Tiruchirappalli, Tamil Nadu - 620015";
        private String termsAndConditions = "1. Demo GST Tax Invoice for internal ERP audit workflow.\n2. Goods once dispatched are subject to Tiruchirappalli jurisdiction.";
        private BigDecimal varianceTolerancePct = new BigDecimal("3.00");
    }

    @Getter
    @Setter
    public static class Seed {
        private boolean demoUsers = false;
        private boolean benchmark = false;
        private String demoPassword;
    }

    @Getter
    @Setter
    public static class Cors {
        private List<String> allowedOrigins = List.of("http://localhost:5173", "http://localhost:3000");
    }
}
