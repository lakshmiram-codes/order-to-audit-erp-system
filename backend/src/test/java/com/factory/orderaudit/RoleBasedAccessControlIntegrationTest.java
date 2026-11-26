package com.factory.orderaudit;

import com.factory.orderaudit.customer.CustomerRepository;
import com.factory.orderaudit.product.ProductRepository;
import com.factory.orderaudit.user.UserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RoleBasedAccessControlIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private UserRepository userRepository;

    private String login(String username, String password) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of("username", username, "password", password));
        String resp = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(resp).path("data").path("token").asText();
    }

    @Test
    void enforcesAllFiveRolesAcrossProtectedEndpoints() throws Exception {
        String salesmanToken = login("salesman_a", "Password@123");
        String adminToken = login("admin", "Password@123");
        String supervisorToken = login("supervisor", "Password@123");
        String auditorToken = login("auditor", "Password@123");
        String ownerToken = login("owner", "Password@123");

        Long retailerAId = customerRepository.findByCode("CUST-RET-A").orElseThrow().getId();
        Long murukkuId = productRepository.findBySku("MRK-200G").orElseThrow().getId();

        // 1. Unauthenticated access must fail with 401
        mockMvc.perform(get("/api/orders")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/inventory/summary")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/reports/dashboard")).andExpect(status().isUnauthorized());

        // 2. SALESMAN: own order creation & products read allowed; cannot approve orders or view inventory/BOM/payments/audit
        String salesmanOrder = objectMapper.writeValueAsString(Map.of(
                "customerId", retailerAId,
                "items", List.of(Map.of("productId", murukkuId, "quantity", 2))
        ));
        String createdOrderJson = mockMvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + salesmanToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(salesmanOrder))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long orderId = objectMapper.readTree(createdOrderJson).path("data").path("id").asLong();

        mockMvc.perform(get("/api/products").header("Authorization", "Bearer " + salesmanToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/orders/" + orderId + "/approve")
                        .header("Authorization", "Bearer " + salesmanToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/inventory/summary")
                        .header("Authorization", "Bearer " + salesmanToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/boms")
                        .header("Authorization", "Bearer " + salesmanToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/payments")
                        .header("Authorization", "Bearer " + salesmanToken))
                .andExpect(status().isForbidden());

        // 3. PRODUCTION_SUPERVISOR: permitted production/BOM/inventory/products/suppliers; cannot read customers, approve orders, or read invoices/payments
        mockMvc.perform(get("/api/boms").header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/products").header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/suppliers").header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/inventory/summary").header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/production-runs").header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/customers").header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/orders/" + orderId + "/approve").header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/invoices").header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/payments").header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isForbidden());

        // 4. ACCOUNTANT_AUDITOR: read-only access to reports, financial registers, customers, products, suppliers, BOMs, audit logs; mutations return 403
        mockMvc.perform(get("/api/reports/dashboard").header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/customers").header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/products").header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/suppliers").header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/boms").header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/invoices").header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/payments").header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/audit-logs").header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + auditorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(salesmanOrder))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/invoices")
                        .header("Authorization", "Bearer " + auditorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"salesOrderId\":" + orderId + "}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/payments")
                        .header("Authorization", "Bearer " + auditorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":" + retailerAId + ",\"amount\":100,\"paymentMode\":\"NEFT\",\"allocations\":[]}"))
                .andExpect(status().isForbidden());

        // 5. ADMIN: can approve order and manage operational masters
        mockMvc.perform(post("/api/orders/" + orderId + "/approve?allowShortage=true")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        // 6. OWNER: can read dashboards, reports, customers, products, suppliers, BOMs, audit logs, users; transactional mutations restricted
        mockMvc.perform(get("/api/reports/dashboard").header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/suppliers").header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/boms").header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/audit-logs").header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/users").header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/invoices")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"salesOrderId\":" + orderId + "}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void userManagementJwtInvalidationAndSelfResetProtection() throws Exception {
        String adminToken = login("admin", "Password@123");
        String ownerToken = login("owner", "Password@123");
        String auditorToken = login("auditor", "Password@123");
        String suffix = UUID.randomUUID().toString().substring(0, 6);

        long adminId = userRepository.findByUsername("admin").orElseThrow().getId();
        long ownerId = userRepository.findByUsername("owner").orElseThrow().getId();

        // Both ADMIN and OWNER are blocked from using admin reset on their own account
        mockMvc.perform(post("/api/users/" + adminId + "/reset-password")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newPassword\":\"BypassAttempt@123\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("/api/auth/change-password")));

        mockMvc.perform(post("/api/users/" + ownerId + "/reset-password")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newPassword\":\"BypassAttempt@123\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("/api/auth/change-password")));

        // ADMIN cannot reset an OWNER's password (403)
        mockMvc.perform(post("/api/users/" + ownerId + "/reset-password")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newPassword\":\"TakeoverAttempt@123\"}"))
                .andExpect(status().isForbidden());

        // Non-admin/non-owner cannot create users (403)
        String newUserPayload = objectMapper.writeValueAsString(Map.of(
                "username", "staff_" + suffix,
                "fullName", "New Staff Member",
                "email", "staff_" + suffix + "@cauverysnacks.in",
                "phone", "9800000001",
                "password", "StrongPass@123",
                "roles", List.of("SALESMAN")
        ));
        mockMvc.perform(post("/api/users")
                        .header("Authorization", "Bearer " + auditorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(newUserPayload))
                .andExpect(status().isForbidden());

        // ADMIN cannot create an OWNER account (403)
        String escalatedPayload = objectMapper.writeValueAsString(Map.of(
                "username", "rogue_owner_" + suffix,
                "fullName", "Rogue Owner",
                "email", "rogue_" + suffix + "@cauverysnacks.in",
                "password", "StrongPass@123",
                "roles", List.of("OWNER")
        ));
        mockMvc.perform(post("/api/users")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(escalatedPayload))
                .andExpect(status().isForbidden());

        // ADMIN creates a SALESMAN user cleanly (no passwordHash returned)
        String createdJson = mockMvc.perform(post("/api/users")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(newUserPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.username").value("staff_" + suffix))
                .andExpect(jsonPath("$.data.passwordHash").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        long createdUserId = objectMapper.readTree(createdJson).path("data").path("id").asLong();

        // Newly created user logs in -> receives token v0
        String tokenBeforePasswordChange = login("staff_" + suffix, "StrongPass@123");
        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + tokenBeforePasswordChange))
                .andExpect(status().isOk());

        // User changes own password -> old token v0 MUST be immediately rejected (401); adminToken remains unaffected
        mockMvc.perform(post("/api/auth/change-password")
                        .header("Authorization", "Bearer " + tokenBeforePasswordChange)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"StrongPass@123\",\"newPassword\":\"RotatedPass@456\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + tokenBeforePasswordChange))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        // Fresh login after password change succeeds and yields token v1
        String tokenAfterPasswordChange = login("staff_" + suffix, "RotatedPass@456");
        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + tokenAfterPasswordChange))
                .andExpect(status().isOk());

        // ADMIN resets target user's password -> token v1 MUST be immediately rejected (401); adminToken still works
        mockMvc.perform(post("/api/users/" + createdUserId + "/reset-password")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newPassword\":\"AdminReset@789\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + tokenAfterPasswordChange))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        // Fresh login with admin-reset password works
        login("staff_" + suffix, "AdminReset@789");

        // ADMIN cannot elevate user to OWNER (403), whereas OWNER can update roles
        mockMvc.perform(put("/api/users/" + createdUserId + "/roles")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\":[\"OWNER\"]}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/users/" + createdUserId + "/roles")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roles\":[\"PRODUCTION_SUPERVISOR\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.roles[0]").value("PRODUCTION_SUPERVISOR"));

        // Non-admin user cannot change lock status (403); ADMIN cannot lock self (400) or OWNER (403)
        mockMvc.perform(patch("/api/users/" + createdUserId + "/lock?locked=true")
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/users/" + adminId + "/lock?locked=true")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest());
        mockMvc.perform(patch("/api/users/" + ownerId + "/lock?locked=true")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isForbidden());

        // ADMIN deactivates the created user -> login returns generic 401
        mockMvc.perform(patch("/api/users/" + createdUserId + "/status?active=false")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(false));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"staff_" + suffix + "\",\"password\":\"AdminReset@789\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid username or password"));
    }
}
