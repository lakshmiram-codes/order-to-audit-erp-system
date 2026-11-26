package com.factory.orderaudit;

import com.factory.orderaudit.audit.AuditLog;
import com.factory.orderaudit.audit.AuditLogRepository;
import com.factory.orderaudit.user.Role;
import com.factory.orderaudit.user.RoleName;
import com.factory.orderaudit.user.RoleRepository;
import com.factory.orderaudit.user.User;
import com.factory.orderaudit.user.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthControllerIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Value("${app.jwt.secret}")
    private String jwtSecret;

    @Test
    void loginWithUsernameAndEmailAndLogoutAuditTrail() throws Exception {
        // Login via username
        String loginBody = """
                {"username":"salesman_a","password":"Password@123"}
                """;
        String responseJson = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.token").isNotEmpty())
                .andExpect(jsonPath("$.data.roles[0]").value("SALESMAN"))
                .andExpect(jsonPath("$.data.passwordHash").doesNotExist())
                .andReturn().getResponse().getContentAsString();

        JsonNode root = objectMapper.readTree(responseJson);
        String token = root.path("data").path("token").asText();

        mockMvc.perform(get("/api/auth/me")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value("salesman_a"))
                .andExpect(jsonPath("$.data.passwordHash").doesNotExist());

        // Login via email
        String emailLoginBody = """
                {"username":"ADMIN@cauverysnacks.in","password":"Password@123"}
                """;
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(emailLoginBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value("admin"))
                .andExpect(jsonPath("$.data.roles[0]").value("ADMIN"));

        // Logout acknowledges stateless JWT client removal and records audit log
        mockMvc.perform(post("/api/auth/logout")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        List<AuditLog> authLogs = auditLogRepository.search("AUTH", "salesman_a", org.springframework.data.domain.PageRequest.of(0, 20)).getContent();
        assertTrue(authLogs.stream().anyMatch(l -> "LOGIN_SUCCESS".equals(l.getAction())));
        assertTrue(authLogs.stream().anyMatch(l -> "LOGOUT".equals(l.getAction())));
        for (AuditLog log : authLogs) {
            assertFalse(log.getDetails() != null && log.getDetails().contains(token), "Audit log must never contain JWT token");
            assertFalse(log.getDetails() != null && log.getDetails().contains("Password@123"), "Audit log must never contain password");
        }
    }

    @Test
    void invalidCredentialsUnknownUserAndValidationFailures() throws Exception {
        // Wrong password -> 401
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"admin","password":"WrongPassword"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));

        // Unknown user -> 401
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"nonexistent_user","password":"Password@123"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));

        // Missing username / password -> 400
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"","password":""}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void inactiveUserCannotLoginAndExistingTokenIsRejectedImmediately() throws Exception {
        String uname = "temp_inactive_" + UUID.randomUUID().toString().substring(0, 8);
        Role salesmanRole = roleRepository.findByName(RoleName.SALESMAN).orElseThrow();
        User u = new User();
        u.setUsername(uname);
        u.setFullName("Temporary Salesman");
        u.setEmail(uname + "@cauverysnacks.in");
        u.setPasswordHash(passwordEncoder.encode("Password@123"));
        u.setActive(true);
        u.setRoles(Set.of(salesmanRole));
        u = userRepository.save(u);
        final Long targetUserId = u.getId();

        String resp = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + uname + "\",\"password\":\"Password@123\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String token = objectMapper.readTree(resp).path("data").path("token").asText();

        // Deactivate user
        u.setActive(false);
        userRepository.save(u);

        // Existing token must be rejected on subsequent API calls
        mockMvc.perform(get("/api/auth/me")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());

        // Inactive login must return identical generic 401 message (no account-status leak)
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + uname + "\",\"password\":\"Password@123\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("Invalid username or password"));

        // Internal audit log still records the underlying DisabledException safely
        List<AuditLog> failedLogs = auditLogRepository
                .search("AUTH", uname, org.springframework.data.domain.PageRequest.of(0, 10))
                .getContent();
        assertTrue(failedLogs.stream().anyMatch(l ->
                "LOGIN_FAILED".equals(l.getAction())
                        && l.getDetails() != null
                        && l.getDetails().contains("DisabledException")));
    }

    @Test
    void loginRateLimitingThrottlesRepeatedFailuresWithoutPermanentLockout() throws Exception {
        String targetUser = "throttle_probe_" + UUID.randomUUID().toString().substring(0, 8);
        Role salesmanRole = roleRepository.findByName(RoleName.SALESMAN).orElseThrow();
        User u = new User();
        u.setUsername(targetUser);
        u.setFullName("Throttle Probe User");
        u.setEmail(targetUser + "@cauverysnacks.in");
        u.setPasswordHash(passwordEncoder.encode("Password@123"));
        u.setActive(true);
        u.setRoles(Set.of(salesmanRole));
        userRepository.save(u);

        String wrongPayload = "{\"username\":\"" + targetUser + "\",\"password\":\"WrongPassword\"}";
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(wrongPayload))
                    .andExpect(status().isUnauthorized());
        }

        // 6th attempt must trigger temporary 429 cooldown with Retry-After header
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(wrongPayload))
                .andExpect(status().isTooManyRequests())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().exists("Retry-After"));

        // Other accounts (and public client-config) remain completely unaffected
        mockMvc.perform(get("/api/auth/client-config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.demoLoginEnabled").value(true));
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"Password@123\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void missingMalformedExpiredAndBadSignatureJwtReturnUnauthorized() throws Exception {
        // Missing token
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized());

        // Malformed token
        mockMvc.perform(get("/api/auth/me")
                        .header("Authorization", "Bearer not.a.valid.jwt"))
                .andExpect(status().isUnauthorized());

        // Expired token signed with real secret
        SecretKey key = Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8));
        String expiredToken = Jwts.builder()
                .subject("admin")
                .issuedAt(new Date(System.currentTimeMillis() - 120_000))
                .expiration(new Date(System.currentTimeMillis() - 60_000))
                .signWith(key)
                .compact();
        mockMvc.perform(get("/api/auth/me")
                        .header("Authorization", "Bearer " + expiredToken))
                .andExpect(status().isUnauthorized());

        // Invalid signature signed with attacker key
        SecretKey wrongKey = Keys.hmacShaKeyFor("attacker-forged-secret-key-at-least-32-chars!!".getBytes(StandardCharsets.UTF_8));
        String forgedToken = Jwts.builder()
                .subject("owner")
                .claim("roles", List.of("OWNER"))
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(wrongKey)
                .compact();
        mockMvc.perform(get("/api/auth/me")
                        .header("Authorization", "Bearer " + forgedToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void lockedUserCannotLoginExistingJwtRejectedAndUnlockRestoresAccess() throws Exception {
        String uname = "temp_locked_" + UUID.randomUUID().toString().substring(0, 8);
        Role salesmanRole = roleRepository.findByName(RoleName.SALESMAN).orElseThrow();
        User u = new User();
        u.setUsername(uname);
        u.setFullName("Temp Locked User");
        u.setEmail(uname + "@cauverysnacks.in");
        u.setPasswordHash(passwordEncoder.encode("Password@123"));
        u.setActive(true);
        u.setAccountLocked(false);
        u.setRoles(Set.of(salesmanRole));
        u = userRepository.save(u);
        final Long targetUserId = u.getId();

        // Log in before lock
        String loginResp = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + uname + "\",\"password\":\"Password@123\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String activeToken = objectMapper.readTree(loginResp).path("data").path("token").asText();

        String adminLoginResp = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"Password@123\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String adminToken = objectMapper.readTree(adminLoginResp).path("data").path("token").asText();

        // Admin locks user account while active remains true
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/api/users/" + u.getId() + "/lock?locked=true")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(true))
                .andExpect(jsonPath("$.data.accountLocked").value(true));

        // Previously issued JWT must immediately fail with 401
        mockMvc.perform(get("/api/auth/me")
                        .header("Authorization", "Bearer " + activeToken))
                .andExpect(status().isUnauthorized());

        // Login while locked must return generic HTTP 401 (no status leak) and log LockedException internally
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + uname + "\",\"password\":\"Password@123\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("Invalid username or password"));

        List<AuditLog> lockFailedLogs = auditLogRepository
                .search("AUTH", uname, org.springframework.data.domain.PageRequest.of(0, 10))
                .getContent();
        assertTrue(lockFailedLogs.stream().anyMatch(l ->
                "LOGIN_FAILED".equals(l.getAction())
                        && l.getDetails() != null
                        && l.getDetails().contains("LockedException")));

        // Admin unlocks account -> login succeeds again
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/api/users/" + u.getId() + "/lock?locked=false")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accountLocked").value(false));

        String unlockedResp = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + uname + "\",\"password\":\"Password@123\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String newToken = objectMapper.readTree(unlockedResp).path("data").path("token").asText();

        mockMvc.perform(get("/api/auth/me")
                        .header("Authorization", "Bearer " + newToken))
                .andExpect(status().isOk());

        List<AuditLog> userAuditLogs = auditLogRepository
                .search("USER", "admin", org.springframework.data.domain.PageRequest.of(0, 30))
                .getContent();
        assertTrue(userAuditLogs.stream().anyMatch(l -> "ACCOUNT_LOCKED".equals(l.getAction()) && l.getEntityId().equals(targetUserId)));
        assertTrue(userAuditLogs.stream().anyMatch(l -> "ACCOUNT_UNLOCKED".equals(l.getAction()) && l.getEntityId().equals(targetUserId)));
    }
}
