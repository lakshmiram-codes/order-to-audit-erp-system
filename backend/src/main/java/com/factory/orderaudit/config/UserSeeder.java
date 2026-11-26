package com.factory.orderaudit.config;

import com.factory.orderaudit.user.Role;
import com.factory.orderaudit.user.RoleName;
import com.factory.orderaudit.user.RoleRepository;
import com.factory.orderaudit.user.User;
import com.factory.orderaudit.user.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

@Component
@Order(1)
@RequiredArgsConstructor
public class UserSeeder implements ApplicationRunner {

    public static final String DEFAULT_DEMO_PASSWORD = "Password@123";

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        seedUser("admin", "Factory Admin", "admin@cauverysnacks.in", "9840000001", RoleName.ADMIN);
        seedUser("salesman_a", "Salesman A (Karthik)", "salesman.a@cauverysnacks.in", "9840000002", RoleName.SALESMAN);
        seedUser("salesman_b", "Salesman B (Arjun)", "salesman.b@cauverysnacks.in", "9840000003", RoleName.SALESMAN);
        seedUser("supervisor", "Production Supervisor (Murugan)", "supervisor@cauverysnacks.in", "9840000004", RoleName.PRODUCTION_SUPERVISOR);
        seedUser("auditor", "External Auditor (Meenakshi)", "auditor@cauverysnacks.in", "9840000005", RoleName.ACCOUNTANT_AUDITOR);
        seedUser("owner", "Factory Owner (Sundaram)", "owner@cauverysnacks.in", "9840000006", RoleName.OWNER);
    }

    private void seedUser(String username, String fullName, String email, String phone, RoleName roleName) {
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
        user.setPasswordHash(passwordEncoder.encode(DEFAULT_DEMO_PASSWORD));
        user.setActive(true);
        user.setRoles(Set.of(role));
        userRepository.save(user);
    }
}
