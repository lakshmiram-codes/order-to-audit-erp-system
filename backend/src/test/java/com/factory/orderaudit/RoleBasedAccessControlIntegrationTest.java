package com.factory.orderaudit;

import com.factory.orderaudit.customer.CustomerRepository;
import com.factory.orderaudit.product.ProductRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.util.List;
import java.util.Map;
import java.util.UUID;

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

        // 2. SALESMAN: own order creation allowed; cannot approve orders or view inventory/BOM/payments/audit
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

        // 3. PRODUCTION_SUPERVISOR: permitted production/BOM/inventory; cannot read customers, approve orders, or read invoices/payments
        mockMvc.perform(get("/api/boms").header("Authorization", "Bearer " + supervisorToken))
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

        // 4. ACCOUNTANT_AUDITOR: read-only access to reports, financial registers, audit logs; mutations must return 403
        mockMvc.perform(get("/api/reports/dashboard").header("Authorization", "Bearer " + auditorToken))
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

        // 6. OWNER: can read dashboards, reports, audit logs, users; transactional mutations restricted to operational roles
        mockMvc.perform(get("/api/reports/dashboard").header("Authorization", "Bearer " + ownerToken))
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
    void userManagementAndPrivilegeEscalationPrevention() throws Exception {
        String adminToken = login("admin", "Password@123");
        String ownerToken = login("owner", "Password@123");
        String auditorToken = login("auditor", "Password@123");
        String suffix = UUID.randomUUID().toString().substring(0, 6);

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

        // Newly created user can log in immediately
        String newStaffToken = login("staff_" + suffix, "StrongPass@123");

        // User can change their own password cleanly
        mockMvc.perform(post("/api/auth/change-password")
                        .header("Authorization", "Bearer " + newStaffToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"StrongPass@123\",\"newPassword\":\"RotatedPass@456\"}"))
                .andExpect(status().isOk());

        login("staff_" + suffix, "RotatedPass@456");

        // ADMIN cannot elevate the user to OWNER (403), whereas OWNER can update roles to PRODUCTION_SUPERVISOR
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

        // ADMIN deactivates the created user -> login immediately blocked (403)
        mockMvc.perform(patch("/api/users/" + createdUserId + "/status?active=false")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(false));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"staff_" + suffix + "\",\"password\":\"RotatedPass@456\"}"))
                .andExpect(status().isForbidden());
    }
}
