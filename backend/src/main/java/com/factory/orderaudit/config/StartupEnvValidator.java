package com.factory.orderaudit.config;

import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.EnvironmentAware;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Fails fast before DataSource / Flyway / JPA initialization when required environment
 * configuration is missing, preventing cryptic connection or Hibernate validation errors.
 */
@Component
@Profile("!test")
public class StartupEnvValidator implements BeanFactoryPostProcessor, EnvironmentAware, Ordered {

    private Environment environment;

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) throws BeansException {
        if (environment == null || environment.acceptsProfiles(Profiles.of("test"))) {
            return;
        }
        validate(environment);
    }

    public static void validate(Environment env) {
        List<String> errors = new ArrayList<>();

        String dbUrl = env.getProperty("spring.datasource.url", "");
        String dbUser = env.getProperty("spring.datasource.username", "");
        String dbPassword = env.getProperty("spring.datasource.password", "");
        String jwtSecret = env.getProperty("app.jwt.secret", "");
        boolean seedDemoUsers = Boolean.parseBoolean(env.getProperty("app.seed.demo-users", "false"));
        String demoPassword = env.getProperty("app.seed.demo-password", "");

        if (dbUrl.isBlank()) {
            errors.add("SPRING_DATASOURCE_URL (spring.datasource.url) is required");
        }
        if (dbUser.isBlank()) {
            errors.add("SPRING_DATASOURCE_USERNAME (spring.datasource.username) is required");
        }
        if (dbPassword.isBlank()) {
            errors.add("SPRING_DATASOURCE_PASSWORD (spring.datasource.password) is required");
        }
        if (jwtSecret.isBlank() || jwtSecret.length() < 32) {
            errors.add("JWT_SECRET (app.jwt.secret) is required and must be at least 32 characters long");
        } else if (env.acceptsProfiles(Profiles.of("prod"))
                && (jwtSecret.contains("dev-only")
                || jwtSecret.contains("change-in-production")
                || jwtSecret.contains("test-only")
                || jwtSecret.contains("replace-with"))) {
            errors.add("JWT_SECRET must not use a dev/test placeholder value when SPRING_PROFILES_ACTIVE=prod");
        }
        if (seedDemoUsers && demoPassword.isBlank()) {
            errors.add("APP_DEMO_PASSWORD (app.seed.demo-password) is required when APP_SEED_DEMO_USERS=true");
        }

        if (!errors.isEmpty()) {
            throw new IllegalStateException(
                    "Missing or invalid required startup configuration:\n - "
                            + String.join("\n - ", errors)
                            + "\nCopy .env.example to .env at the repository root (or export these environment variables) and restart.");
        }
    }
}
