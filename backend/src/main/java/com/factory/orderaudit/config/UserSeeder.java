package com.factory.orderaudit.config;

import com.factory.orderaudit.user.Role;
import com.factory.orderaudit.user.RoleName;
import com.factory.orderaudit.user.RoleRepository;
import com.factory.orderaudit.user.User;
import com.factory.orderaudit.user.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

@Component
@Profile({"dev", "demo", "test"})
@Order(1)
@RequiredArgsConstructor
public class UserSeeder implements ApplicationRunner {

    private final AppProperties appProperties;
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!appProperties.getSeed().isDemoUsers()) {
            return;
        }
        String rawPassword = appProperties.getSeed().getDemoPassword();
        if (rawPassword == null || rawPassword.isBlank()) {
            throw new IllegalStateException("app.seed.demo-password must be provided when app.seed.demo-users=true");
        }
        seedUser("admin", "Factory Admin", "admin@cauverysnacks.in", "9840000001", RoleName.ADMIN, rawPassword);
        seedUser("salesman_a", "Salesman A (Karthik)", "salesman.a@cauverysnacks.in", "9840000002", RoleName.SALESMAN, rawPassword);
        seedUser("salesman_b", "Salesman B (Arjun)", "salesman.b@cauverysnacks.in", "9840000003", RoleName.SALESMAN, rawPassword);
        seedUser("supervisor", "Production Supervisor (Murugan)", "supervisor@cauverysnacks.in", "9840000004", RoleName.PRODUCTION_SUPERVISOR, rawPassword);
        seedUser("auditor", "External Auditor (Meenakshi)", "auditor@cauverysnacks.in", "9840000005", RoleName.ACCOUNTANT_AUDITOR, rawPassword);
        seedUser("owner", "Factory Owner (Sundaram)", "owner@cauverysnacks.in", "9840000006", RoleName.OWNER, rawPassword);
    }

    private void seedUser(String username, String fullName, String email, String phone, RoleName roleName, String rawPassword) {
        if (userRepository.existsByUsername(username)) {
            return;
        }
        Role role = roleRepository.findByName(roleName)
                .orElseThrow(() -> new IllegalStateException("Missing role in DB: " + roleName));
        User user = new User();
        user.setUsername(username);
        user.setFullName(fullName);
        user.setEmail(email);
        user.setPhone(phone);
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setActive(true);
        user.setRoles(Set.of(role));
        userRepository.save(user);
    }
}
