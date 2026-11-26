package com.factory.orderaudit;

import com.factory.orderaudit.customer.CustomerRepository;
import com.factory.orderaudit.product.ProductRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SalesmanAuthorizationIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private ProductRepository productRepository;

    private String login(String username) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of("username", username, "password", "Password@123"));
        String resp = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(resp).path("data").path("token").asText();
    }

    @Test
    void enforcesCrossSalesmanCustomerOrderAndInvoiceIsolation() throws Exception {
        String salesmanAToken = login("salesman_a");
        String salesmanBToken = login("salesman_b");
        String adminToken = login("admin");
        String auditorToken = login("auditor");
        String ownerToken = login("owner");

        Long retailerAId = customerRepository.findByCode("CUST-RET-A").orElseThrow().getId();
        Long distributorBId = customerRepository.findByCode("CUST-DIST-B").orElseThrow().getId();
        Long murukkuId = productRepository.findBySku("MRK-200G").orElseThrow().getId();

        // Cross-salesman customer detail & pricing must be blocked (403)
        mockMvc.perform(get("/api/customers/" + distributorBId)
                        .header("Authorization", "Bearer " + salesmanAToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/customers/" + distributorBId + "/price/" + murukkuId)
                        .header("Authorization", "Bearer " + salesmanAToken))
                .andExpect(status().isForbidden());

        // Own assigned customer detail & pricing succeeds (200)
        mockMvc.perform(get("/api/customers/" + retailerAId)
                        .header("Authorization", "Bearer " + salesmanAToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/customers/" + retailerAId + "/price/" + murukkuId)
                        .header("Authorization", "Bearer " + salesmanAToken))
                .andExpect(status().isOk());

        // Salesman A cannot place order for Distributor B
        String crossOrderBody = String.format("""
                {"customerId": %d, "items": [{"productId": %d, "quantity": 5}]}
                """, distributorBId, murukkuId);
        mockMvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + salesmanAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(crossOrderBody))
                .andExpect(status().isForbidden());

        // Salesman B places order for Distributor B; Admin approves (backorder) and invoices it
        String bOrderBody = String.format("""
                {"customerId": %d, "items": [{"productId": %d, "quantity": 5}]}
                """, distributorBId, murukkuId);
        String bOrderResp = mockMvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + salesmanBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bOrderBody))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        Long bOrderId = objectMapper.readTree(bOrderResp).path("data").path("id").asLong();

        mockMvc.perform(post("/api/orders/" + bOrderId + "/approve?allowShortage=true")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        String bInvResp = mockMvc.perform(post("/api/invoices")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"salesOrderId\":" + bOrderId + "}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        Long bInvId = objectMapper.readTree(bInvResp).path("data").path("id").asLong();

        // Salesman A cannot view Distributor B's invoice or download its PDF
        mockMvc.perform(get("/api/invoices/" + bInvId)
                        .header("Authorization", "Bearer " + salesmanAToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/invoices/" + bInvId + "/pdf")
                        .header("Authorization", "Bearer " + salesmanAToken))
                .andExpect(status().isForbidden());

        String aInvList = mockMvc.perform(get("/api/invoices")
                        .header("Authorization", "Bearer " + salesmanAToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        for (JsonNode inv : objectMapper.readTree(aInvList).path("data")) {
            assertNotEquals(bInvId, inv.path("id").asLong(), "Salesman A list must not include Salesman B's invoice");
        }

        // Salesman B, Admin, Owner, and Auditor can view Distributor B's invoice and PDF
        for (String tok : new String[]{salesmanBToken, adminToken, ownerToken, auditorToken}) {
            mockMvc.perform(get("/api/invoices/" + bInvId)
                            .header("Authorization", "Bearer " + tok))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/api/invoices/" + bInvId + "/pdf")
                            .header("Authorization", "Bearer " + tok))
                    .andExpect(status().isOk());
        }
    }
}
