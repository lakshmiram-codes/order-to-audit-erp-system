package com.factory.orderaudit;

import com.factory.orderaudit.customer.CustomerRepository;
import com.factory.orderaudit.inventory.InventoryItem;
import com.factory.orderaudit.inventory.InventoryItemRepository;
import com.factory.orderaudit.inventory.InventoryService;
import com.factory.orderaudit.inventory.StockTransactionType;
import com.factory.orderaudit.product.ProductRepository;
import com.factory.orderaudit.user.User;
import com.factory.orderaudit.user.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MasterDataIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private InventoryItemRepository inventoryItemRepository;

    @Autowired
    private InventoryService inventoryService;

    private String login(String username) throws Exception {
        String resp = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", username,
                                "password", "Password@123"
                        ))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(resp).path("data").path("token").asText();
    }

    @Test
    void customerLifecycleValidationSearchFilterAndInactiveOrderGuard() throws Exception {
        String adminToken = login("admin");
        String salesmanAToken = login("salesman_a");
        String auditorToken = login("auditor");
        String ownerToken = login("owner");
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();

        long salesmanAId = userRepository.findByUsername("salesman_a").orElseThrow().getId();
        long murukkuId = productRepository.findBySku("MRK-200G").orElseThrow().getId();

        // Reject invalid GSTIN
        mockMvc.perform(post("/api/customers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "BADGST-" + suffix,
                                "name", "Bad GST Customer",
                                "customerType", "WHOLESALER",
                                "gstin", "INVALID123",
                                "state", "Tamil Nadu",
                                "stateCode", "33"
                        ))))
                .andExpect(status().isBadRequest());

        // Reject state/stateCode mismatch
        mockMvc.perform(post("/api/customers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "BADST-" + suffix,
                                "name", "State Mismatch Customer",
                                "customerType", "RETAILER",
                                "state", "Karnataka",
                                "stateCode", "33"
                        ))))
                .andExpect(status().isBadRequest());

        // Valid WHOLESALER customer creation
        String createBody = """
                {
                  "code": "CUST-W-%s",
                  "name": "Madurai Wholesale Hub %s",
                  "customerType": "WHOLESALER",
                  "gstin": "33ABCDE1234F1Z5",
                  "pan": "ABCDE1234F",
                  "contactPerson": "Ramesh Kumar",
                  "state": "Tamil Nadu",
                  "stateCode": "33",
                  "phone": "9842100099",
                  "email": "ramesh@maduraihub.in",
                  "creditLimit": 75000,
                  "assignedSalesmanId": %d,
                  "addressLine1": "18 West Masi St",
                  "shippingAddress": "20 Warehouse Rd",
                  "city": "Madurai",
                  "pincode": "625001",
                  "country": "India",
                  "paymentTerms": "Net 45"
                }
                """.formatted(suffix, suffix, salesmanAId);
        String createdJson = mockMvc.perform(post("/api/customers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.customerType").value("WHOLESALER"))
                .andExpect(jsonPath("$.data.pan").value("ABCDE1234F"))
                .andExpect(jsonPath("$.data.city").value("Madurai"))
                .andReturn().getResponse().getContentAsString();
        long customerId = objectMapper.readTree(createdJson).path("data").path("id").asLong();

        // Reject duplicate code
        mockMvc.perform(post("/api/customers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isBadRequest());

        // Search & filter
        String searchResp = mockMvc.perform(get("/api/customers")
                        .param("search", "Madurai")
                        .param("customerType", "WHOLESALER")
                        .param("active", "true")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode foundList = objectMapper.readTree(searchResp).path("data");
        assertTrue(foundList.size() >= 1);

        // Place an order while active -> succeeds
        String orderBody = """
                {"customerId": %d, "items": [{"productId": %d, "quantity": 2}]}
                """.formatted(customerId, murukkuId);
        String orderResp = mockMvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + salesmanAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderBody))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long historicalOrderId = objectMapper.readTree(orderResp).path("data").path("id").asLong();

        // Salesman & Auditor & Owner cannot modify customer
        mockMvc.perform(put("/api/customers/" + customerId)
                        .header("Authorization", "Bearer " + salesmanAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/customers/" + customerId)
                        .header("Authorization", "Bearer " + auditorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch("/api/customers/" + customerId + "/status?active=false")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isForbidden());

        // Admin updates and then deactivates customer
        mockMvc.perform(patch("/api/customers/" + customerId + "/status?active=false")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(false));

        // Inactive customer blocked from new order, while historical order remains accessible
        mockMvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + salesmanAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderBody))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/orders/" + historicalOrderId)
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk());
    }

    @Test
    void supplierLifecycleValidationFilterInactivePurchaseGuardAndRbac() throws Exception {
        String adminToken = login("admin");
        String supervisorToken = login("supervisor");
        String auditorToken = login("auditor");
        String salesmanToken = login("salesman_a");
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();

        // Reject invalid GSTIN
        mockMvc.perform(post("/api/suppliers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "code": "SUP-BAD-%s",
                                  "name": "Bad GST Supplier",
                                  "gstin": "BADGST",
                                  "state": "Tamil Nadu",
                                  "stateCode": "33"
                                }
                                """.formatted(suffix)))
                .andExpect(status().isBadRequest());

        String createSup = """
                {
                  "code": "SUP-%s",
                  "name": "Erode Oil Suppliers %s",
                  "gstin": "33AABCE4455K1Z8",
                  "contactPerson": "Murugan S",
                  "state": "Tamil Nadu",
                  "stateCode": "33",
                  "pincode": "638001",
                  "phone": "9443200111",
                  "email": "sales@erodeoil.in",
                  "address": "Perundurai Road, Erode",
                  "paymentTerms": "Net 15",
                  "supplierCategory": "RAW_MATERIAL"
                }
                """.formatted(suffix, suffix);
        String createdJson = mockMvc.perform(post("/api/suppliers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createSup))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.supplierCategory").value("RAW_MATERIAL"))
                .andReturn().getResponse().getContentAsString();
        long supplierId = objectMapper.readTree(createdJson).path("data").path("id").asLong();

        // Duplicate supplier code rejected
        mockMvc.perform(post("/api/suppliers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createSup))
                .andExpect(status().isBadRequest());

        // Search and filter
        mockMvc.perform(get("/api/suppliers")
                        .param("search", "Erode")
                        .param("category", "RAW_MATERIAL")
                        .param("active", "true")
                        .header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray());

        // Unauthorized roles cannot mutate supplier
        for (String tok : List.of(supervisorToken, auditorToken, salesmanToken)) {
            mockMvc.perform(put("/api/suppliers/" + supplierId)
                            .header("Authorization", "Bearer " + tok)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(createSup))
                    .andExpect(status().isForbidden());
        }

        // Deactivate supplier -> cannot be used in new purchase
        mockMvc.perform(patch("/api/suppliers/" + supplierId + "/status?active=false")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(false));

        InventoryItem flour = inventoryItemRepository.findByCode("RM-FLOUR").orElseThrow();
        String purchaseBody = """
                {
                  "supplierId": %d,
                  "items": [{"inventoryItemId": %d, "quantity": 10, "unitRate": 44.00}]
                }
                """.formatted(supplierId, flour.getId());
        mockMvc.perform(post("/api/purchases")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(purchaseBody))
                .andExpect(status().isBadRequest());
    }

    @Test
    void productPackSizeAndPricingLifecycleOverlapValidationAndHistoricalInvoiceSafety() throws Exception {
        String adminToken = login("admin");
        String salesmanToken = login("salesman_a");
        String auditorToken = login("auditor");
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();

        // Reject negative GST or negative base price
        mockMvc.perform(post("/api/products")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sku": "BAD-%s",
                                  "name": "Invalid Negative Product",
                                  "category": "Traditional Snacks",
                                  "hsnCode": "19059090",
                                  "gstRate": -5,
                                  "baseSellingPrice": 50,
                                  "unitCode": "packet"
                                }
                                """.formatted(suffix)))
                .andExpect(status().isBadRequest());

        // Create FINISHED_GOOD product
        String createProd = """
                {
                  "sku": "THN-%s",
                  "name": "Thattai %s",
                  "category": "Traditional Snacks",
                  "productType": "FINISHED_GOOD",
                  "description": "Crispy rice crackers",
                  "hsnCode": "19059090",
                  "gstRate": 5.00,
                  "baseSellingPrice": 45.00,
                  "unitCode": "packet",
                  "packWeightGrams": 200,
                  "packetsPerCarton": 20,
                  "reorderLevel": 15
                }
                """.formatted(suffix, suffix);
        String prodJson = mockMvc.perform(post("/api/products")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createProd))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.productType").value("FINISHED_GOOD"))
                .andReturn().getResponse().getContentAsString();
        long productId = objectMapper.readTree(prodJson).path("data").path("id").asLong();
        long pack200Id = objectMapper.readTree(prodJson).path("data").path("packSizes").get(0).path("id").asLong();

        // Duplicate SKU rejected
        mockMvc.perform(post("/api/products")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createProd))
                .andExpect(status().isBadRequest());

        // Add 500 g pack size & verify duplicate pack label rejected
        String add500Body = """
                {"packLabel": "500 g", "netWeightGrams": 500, "unitCode": "packet", "packetsPerCarton": 10, "sellingPrice": 110.00}
                """;
        String ps500Json = mockMvc.perform(post("/api/products/" + productId + "/pack-sizes")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(add500Body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long pack500Id = objectMapper.readTree(ps500Json).path("data").path("id").asLong();

        mockMvc.perform(post("/api/products/" + productId + "/pack-sizes")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(add500Body))
                .andExpect(status().isBadRequest());

        // Stock added to 200g must remain completely isolated from 500g
        User admin = userRepository.findByUsername("admin").orElseThrow();
        InventoryItem fg200 = inventoryItemRepository.findByPackSizeId(pack200Id).orElseThrow();
        inventoryService.recordReceipt(
                fg200.getId(), new BigDecimal("40"), "packet", new BigDecimal("25"),
                StockTransactionType.OPENING, "OPENING_SEED", fg200.getId(), "OPEN-" + suffix,
                LocalDate.now(), admin, "Seed 200g pack");
        assertEquals(0, new BigDecimal("40").compareTo(inventoryService.getAvailableStockForPackSize(productId, pack200Id)));
        assertEquals(0, BigDecimal.ZERO.compareTo(inventoryService.getAvailableStockForPackSize(productId, pack500Id)));

        // Cross-product pack-size association must be rejected on order
        long murukkuId = productRepository.findBySku("MRK-200G").orElseThrow().getId();
        long retailerAId = customerRepository.findByCode("CUST-RET-A").orElseThrow().getId();
        mockMvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + salesmanToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerId": %d, "items": [{"productId": %d, "packSizeId": %d, "quantity": 1}]}
                                """.formatted(retailerAId, murukkuId, pack500Id)))
                .andExpect(status().isBadRequest());

        // Product pricing: create valid STANDARD schedule & reject overlapping active schedule
        LocalDate today = LocalDate.now();
        mockMvc.perform(post("/api/products/" + productId + "/prices")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "packSizeId": %d,
                                  "priceListName": "STANDARD",
                                  "unitPrice": 105.00,
                                  "effectiveFrom": "%s",
                                  "effectiveTo": "%s"
                                }
                                """.formatted(pack500Id, today.minusDays(5), today.plusDays(10))))
                .andExpect(status().isCreated());

        // Overlapping date range rejected
        mockMvc.perform(post("/api/products/" + productId + "/prices")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "packSizeId": %d,
                                  "priceListName": "STANDARD",
                                  "unitPrice": 115.00,
                                  "effectiveFrom": "%s",
                                  "effectiveTo": "%s"
                                }
                                """.formatted(pack500Id, today, today.plusDays(20))))
                .andExpect(status().isBadRequest());

        // Verify resolved price uses STANDARD 500g price (105.00), then add CustomerPrice (98.00) which overrides it
        mockMvc.perform(get("/api/customers/" + retailerAId + "/price/" + productId)
                        .param("packSizeId", String.valueOf(pack500Id))
                        .header("Authorization", "Bearer " + salesmanToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unitPrice").value(105.00));

        mockMvc.perform(post("/api/customers/" + retailerAId + "/prices")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "productId": %d,
                                  "packSizeId": %d,
                                  "customPrice": 98.00,
                                  "effectiveFrom": "%s",
                                  "effectiveTo": "%s"
                                }
                                """.formatted(productId, pack500Id, today.minusDays(1), today.plusDays(5))))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/customers/" + retailerAId + "/price/" + productId)
                        .param("packSizeId", String.valueOf(pack500Id))
                        .header("Authorization", "Bearer " + salesmanToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unitPrice").value(98.00));

        // Expired/future date falls back to PackSize sellingPrice (110.00) since ProductPrice & CustomerPrice are not active then
        mockMvc.perform(get("/api/customers/" + retailerAId + "/price/" + productId)
                        .param("packSizeId", String.valueOf(pack500Id))
                        .param("date", today.plusDays(60).toString())
                        .header("Authorization", "Bearer " + salesmanToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unitPrice").value(110.00));

        // Create order + approve + invoice at current 200g base price (45.00), then add future higher price and verify historical invoice price stays 45.00
        String ordResp = mockMvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + salesmanToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerId": %d, "items": [{"productId": %d, "packSizeId": %d, "quantity": 5}]}
                                """.formatted(retailerAId, productId, pack200Id)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long orderId = objectMapper.readTree(ordResp).path("data").path("id").asLong();

        mockMvc.perform(post("/api/orders/" + orderId + "/approve")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());
        String invResp = mockMvc.perform(post("/api/invoices")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"salesOrderId\":" + orderId + "}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.items[0].unitPrice").value(45.00))
                .andReturn().getResponse().getContentAsString();
        long invoiceId = objectMapper.readTree(invResp).path("data").path("id").asLong();

        // Update product baseSellingPrice to 65.00 and deactivate product -> historical invoice preserves 45.00, new orders blocked
        mockMvc.perform(post("/api/customers/" + retailerAId + "/prices")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"productId": %d, "customPrice": 62.00, "effectiveFrom": "%s"}
                                """.formatted(productId, today)))
                .andExpect(status().isCreated());
        mockMvc.perform(get("/api/invoices/" + invoiceId)
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].unitPrice").value(45.00));

        // Salesman & Auditor cannot modify pricing (403)
        mockMvc.perform(post("/api/products/" + productId + "/prices")
                        .header("Authorization", "Bearer " + salesmanToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"priceListName": "ROGUE", "unitPrice": 1.00, "effectiveFrom": "%s"}
                                """.formatted(today)))
                .andExpect(status().isForbidden());

        // Deactivate product -> blocked from new order
        mockMvc.perform(patch("/api/products/" + productId + "/status?active=false")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(false));

        mockMvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + salesmanToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerId": %d, "items": [{"productId": %d, "packSizeId": %d, "quantity": 1}]}
                                """.formatted(retailerAId, productId, pack200Id)))
                .andExpect(status().isBadRequest());
    }
}
