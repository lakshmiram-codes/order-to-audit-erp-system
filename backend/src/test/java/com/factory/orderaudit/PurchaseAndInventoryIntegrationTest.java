package com.factory.orderaudit;

import com.factory.orderaudit.inventory.*;
import com.factory.orderaudit.purchase.PurchaseDtos;
import com.factory.orderaudit.purchase.PurchaseService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PurchaseAndInventoryIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private InventoryService inventoryService;

    @Autowired
    private PurchaseService purchaseService;

    @Autowired
    private StockBalanceRepository stockBalanceRepository;

    @Autowired
    private StockLedgerRepository stockLedgerRepository;

    private String login(String username) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of("username", username, "password", "Password@123"));
        String resp = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(resp).path("data").path("token").asText();
    }

    private long createSupplier(String adminToken, String suffix) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "code", "SUP-P5-" + suffix,
                "name", "Kovai Agro " + suffix,
                "gstin", "33AABCK4455K1Z8",
                "state", "Tamil Nadu",
                "stateCode", "33",
                "supplierCategory", "RAW_MATERIAL"
        ));
        String resp = mockMvc.perform(post("/api/suppliers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(resp).path("data").path("id").asLong();
    }

    private long createInventoryItem(String adminToken, String code, String name, String itemType,
                                     String unitCode, String reorderLevel) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "code", code,
                "name", name,
                "itemType", itemType,
                "unitCode", unitCode,
                "reorderLevel", new BigDecimal(reorderLevel)
        ));
        String resp = mockMvc.perform(post("/api/inventory/items")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(resp).path("data").path("id").asLong();
    }

    @Test
    void enforcesPhase5RbacAcrossPurchaseAndInventoryEndpoints() throws Exception {
        String adminToken = login("admin");
        String supervisorToken = login("supervisor");
        String auditorToken = login("auditor");
        String ownerToken = login("owner");
        String salesmanToken = login("salesman_a");

        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        long supplierId = createSupplier(adminToken, suffix);
        long itemId = createInventoryItem(adminToken, "RM-RBAC-" + suffix, "RBAC Flour", "RAW_MATERIAL", "kg", "10");

        String poPayload = objectMapper.writeValueAsString(Map.of(
                "supplierId", supplierId,
                "supplierInvoiceNo", "INV-RBAC-" + suffix,
                "receiveImmediately", false,
                "items", List.of(Map.of("inventoryItemId", itemId, "quantity", 10, "unitCode", "kg", "unitRate", 40))
        ));

        String createdPo = mockMvc.perform(post("/api/purchases")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(poPayload))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long poId = objectMapper.readTree(createdPo).path("data").path("id").asLong();

        // Unauthenticated -> 401
        mockMvc.perform(get("/api/purchases")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/purchases").contentType(MediaType.APPLICATION_JSON).content(poPayload))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/inventory/items/" + itemId)).andExpect(status().isUnauthorized());

        // Read allowed for ADMIN, PRODUCTION_SUPERVISOR, ACCOUNTANT_AUDITOR, OWNER; denied for SALESMAN
        for (String tok : List.of(adminToken, supervisorToken, auditorToken, ownerToken)) {
            mockMvc.perform(get("/api/purchases").header("Authorization", "Bearer " + tok)).andExpect(status().isOk());
            mockMvc.perform(get("/api/purchases/" + poId).header("Authorization", "Bearer " + tok)).andExpect(status().isOk());
            mockMvc.perform(get("/api/inventory/items/" + itemId).header("Authorization", "Bearer " + tok)).andExpect(status().isOk());
            mockMvc.perform(get("/api/inventory/alerts").header("Authorization", "Bearer " + tok)).andExpect(status().isOk());
            mockMvc.perform(get("/api/inventory/reconciliation").header("Authorization", "Bearer " + tok)).andExpect(status().isOk());
        }
        mockMvc.perform(get("/api/purchases").header("Authorization", "Bearer " + salesmanToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/purchases/" + poId).header("Authorization", "Bearer " + salesmanToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/inventory/items/" + itemId).header("Authorization", "Bearer " + salesmanToken)).andExpect(status().isForbidden());

        // Writes forbidden for SUPERVISOR, AUDITOR, OWNER, SALESMAN
        String adjPayload = objectMapper.writeValueAsString(Map.of(
                "inventoryItemId", itemId,
                "adjustmentType", "INCREASE",
                "quantity", 5,
                "unitCode", "kg",
                "reason", "Unauthorized test",
                "reasonCode", "OTHER"
        ));
        String openPayload = objectMapper.writeValueAsString(Map.of(
                "inventoryItemId", itemId,
                "quantity", 5,
                "unitCode", "kg",
                "unitCost", 40
        ));
        for (String tok : List.of(supervisorToken, auditorToken, ownerToken, salesmanToken)) {
            mockMvc.perform(post("/api/purchases").header("Authorization", "Bearer " + tok)
                    .contentType(MediaType.APPLICATION_JSON).content(poPayload)).andExpect(status().isForbidden());
            mockMvc.perform(put("/api/purchases/" + poId).header("Authorization", "Bearer " + tok)
                    .contentType(MediaType.APPLICATION_JSON).content(poPayload)).andExpect(status().isForbidden());
            mockMvc.perform(post("/api/purchases/" + poId + "/receive").header("Authorization", "Bearer " + tok))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/purchases/" + poId + "/cancel").header("Authorization", "Bearer " + tok))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/purchases/" + poId + "/reverse").header("Authorization", "Bearer " + tok)
                    .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"denied\"}"))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/inventory/items").header("Authorization", "Bearer " + tok)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"code\":\"X-" + suffix + "\",\"name\":\"X\",\"itemType\":\"RAW_MATERIAL\",\"unitCode\":\"kg\",\"reorderLevel\":1}"))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/inventory/opening-stock").header("Authorization", "Bearer " + tok)
                    .contentType(MediaType.APPLICATION_JSON).content(openPayload)).andExpect(status().isForbidden());
            mockMvc.perform(post("/api/inventory/adjustments").header("Authorization", "Bearer " + tok)
                    .contentType(MediaType.APPLICATION_JSON).content(adjPayload)).andExpect(status().isForbidden());
            mockMvc.perform(post("/api/inventory/reconcile/" + itemId).header("Authorization", "Bearer " + tok))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void fullPurchaseLifecycleValidationsWeightedAverageUnitConversionAndAuditedReversal() throws Exception {
        String adminToken = login("admin");
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        long supplierId = createSupplier(adminToken, suffix);
        long flourId = createInventoryItem(adminToken, "RM-LC-" + suffix, "Gram Flour " + suffix, "RAW_MATERIAL", "kg", "20");
        long pouchId = createInventoryItem(adminToken, "PKG-LC-" + suffix, "200g Pouch " + suffix, "PACKAGING_MATERIAL", "piece", "50");
        long fgId = createInventoryItem(adminToken, "FG-LC-" + suffix, "Finished Snack " + suffix, "FINISHED_GOOD", "packet", "10");

        // Reject FINISHED_GOOD purchase
        mockMvc.perform(post("/api/purchases")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "supplierId", supplierId,
                                "items", List.of(Map.of("inventoryItemId", fgId, "quantity", 5, "unitCode", "packet", "unitRate", 50))
                        ))))
                .andExpect(status().isBadRequest());

        // Reject incompatible unit (litre on kg)
        mockMvc.perform(post("/api/purchases")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "supplierId", supplierId,
                                "items", List.of(Map.of("inventoryItemId", flourId, "quantity", 5, "unitCode", "litre", "unitRate", 40))
                        ))))
                .andExpect(status().isBadRequest());

        // Reject negative unit rate
        mockMvc.perform(post("/api/purchases")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "supplierId", supplierId,
                                "items", List.of(Map.of("inventoryItemId", flourId, "quantity", 5, "unitCode", "kg", "unitRate", -1))
                        ))))
                .andExpect(status().isBadRequest());

        // 1. Create DRAFT purchase PO1 (100 kg @ 42.00 + 500 piece @ 2.00) -> stock must remain 0 while DRAFT
        String po1Create = objectMapper.writeValueAsString(Map.of(
                "supplierId", supplierId,
                "purchaseDate", LocalDate.now().toString(),
                "supplierInvoiceNo", "SINV-001-" + suffix,
                "supplierInvoiceDate", LocalDate.now().toString(),
                "taxAmount", 0,
                "notes", "Initial draft",
                "receiveImmediately", false,
                "items", List.of(
                        Map.of("inventoryItemId", flourId, "quantity", 50, "unitCode", "kg", "unitRate", 40.00),
                        Map.of("inventoryItemId", pouchId, "quantity", 500, "unitCode", "piece", "unitRate", 2.00)
                )
        ));
        String po1Resp = mockMvc.perform(post("/api/purchases")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(po1Create))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andReturn().getResponse().getContentAsString();
        long po1Id = objectMapper.readTree(po1Resp).path("data").path("id").asLong();
        assertEquals(0, BigDecimal.ZERO.compareTo(stockBalanceRepository.findById(flourId).orElseThrow().getQuantityOnHand()));

        // Duplicate supplier invoice number for same supplier rejected
        mockMvc.perform(post("/api/purchases")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(po1Create))
                .andExpect(status().isBadRequest());

        // Edit draft PO1 to 100 kg @ 42.00 + 500 pcs @ 2.00
        mockMvc.perform(put("/api/purchases/" + po1Id)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "supplierId", supplierId,
                                "purchaseDate", LocalDate.now().toString(),
                                "supplierInvoiceNo", "SINV-001-" + suffix,
                                "taxAmount", 0,
                                "receiveImmediately", false,
                                "items", List.of(
                                        Map.of("inventoryItemId", flourId, "quantity", 100, "unitCode", "kg", "unitRate", 42.00),
                                        Map.of("inventoryItemId", pouchId, "quantity", 500, "unitCode", "piece", "unitRate", 2.00)
                                )
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.subtotal").value(5200.00));

        // Receive PO1 -> 100 kg @ 42.00 = 4200.00
        mockMvc.perform(post("/api/purchases/" + po1Id + "/receive")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RECEIVED"))
                .andExpect(jsonPath("$.data.receivedByUsername").value("admin"));

        // Duplicate receive rejected; edit/cancel RECEIVED PO rejected
        mockMvc.perform(post("/api/purchases/" + po1Id + "/receive")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/purchases/" + po1Id + "/cancel")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest());

        // 2. Receive PO2 with 60000 g (= 60 kg) @ 0.045/g (= 2700.00 total) immediately -> 160 kg, 6900.00, avg 43.1250
        String po2Resp = mockMvc.perform(post("/api/purchases")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "supplierId", supplierId,
                                "supplierInvoiceNo", "SINV-002-" + suffix,
                                "receiveImmediately", true,
                                "items", List.of(
                                        Map.of("inventoryItemId", flourId, "quantity", 60000, "unitCode", "g", "unitRate", 0.045, "batchNumber", "B-G2")
                                )
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("RECEIVED"))
                .andExpect(jsonPath("$.data.items[0].baseQuantity").value(60.0))
                .andReturn().getResponse().getContentAsString();
        long po2Id = objectMapper.readTree(po2Resp).path("data").path("id").asLong();

        StockBalance flourAfterPo2 = stockBalanceRepository.findById(flourId).orElseThrow();
        assertEquals(0, new BigDecimal("160.0000").compareTo(flourAfterPo2.getQuantityOnHand()));
        assertEquals(0, new BigDecimal("6900.00").compareTo(flourAfterPo2.getTotalValue()));
        assertEquals(0, new BigDecimal("43.1250").compareTo(flourAfterPo2.getAvgUnitCost()));

        // Item details endpoint returns item summary + quantityIn/quantityOut movements
        mockMvc.perform(get("/api/inventory/items/" + flourId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.item.quantityOnHand").value(160.0))
                .andExpect(jsonPath("$.data.recentMovements[0].quantityIn").value(60.0));

        // 3. Reverse PO2 with mandatory reason -> restores exact 100 kg @ 42.00 = 4200.00, 0.00 reconciliation discrepancy
        mockMvc.perform(post("/api/purchases/" + po2Id + "/reverse")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"   \"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/purchases/" + po2Id + "/reverse")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Quality check failed on batch B-G2\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REVERSED"));

        StockBalance flourAfterRev = stockBalanceRepository.findById(flourId).orElseThrow();
        assertEquals(0, new BigDecimal("100.0000").compareTo(flourAfterRev.getQuantityOnHand()));
        assertEquals(0, new BigDecimal("4200.00").compareTo(flourAfterRev.getTotalValue()));
        assertEquals(0, new BigDecimal("42.0000").compareTo(flourAfterRev.getAvgUnitCost()));

        var recRow = inventoryService.reconcileStock().stream()
                .filter(r -> r.inventoryItemId().equals(flourId))
                .findFirst().orElseThrow();
        assertTrue(recRow.reconciled());

        // 4. Draft cancellation frees invoice number and rejects later receive
        String po3Resp = mockMvc.perform(post("/api/purchases")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "supplierId", supplierId,
                                "supplierInvoiceNo", "SINV-CANCEL-" + suffix,
                                "receiveImmediately", false,
                                "items", List.of(Map.of("inventoryItemId", flourId, "quantity", 10, "unitCode", "kg", "unitRate", 41.00))
                        ))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long po3Id = objectMapper.readTree(po3Resp).path("data").path("id").asLong();

        mockMvc.perform(post("/api/purchases/" + po3Id + "/cancel")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Wrong supplier rate\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"));

        mockMvc.perform(post("/api/purchases/" + po3Id + "/receive")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest());

        // Reusing SINV-CANCEL-* now succeeds since previous draft was cancelled
        mockMvc.perform(post("/api/purchases")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "supplierId", supplierId,
                                "supplierInvoiceNo", "SINV-CANCEL-" + suffix,
                                "receiveImmediately", false,
                                "items", List.of(Map.of("inventoryItemId", flourId, "quantity", 10, "unitCode", "kg", "unitRate", 41.00))
                        ))))
                .andExpect(status().isCreated());
    }

    @Test
    void lowStockOutOfStockFilteringAndPackSizeIsolationWorkAccurately() throws Exception {
        String adminToken = login("admin");
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();

        long lowOutItemId = createInventoryItem(adminToken, "RM-OUT-" + suffix, "Zero Spice " + suffix, "RAW_MATERIAL", "kg", "10");
        long lowNonZeroItemId = createInventoryItem(adminToken, "RM-LOW-" + suffix, "Low Chili " + suffix, "RAW_MATERIAL", "kg", "15");
        long inactiveItemId = createInventoryItem(adminToken, "RM-INACT-" + suffix, "Inactive Salt " + suffix, "RAW_MATERIAL", "kg", "20");

        // Opening 5 kg on RM-LOW (<= 15 reorder, > 0)
        mockMvc.perform(post("/api/inventory/opening-stock")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "inventoryItemId", lowNonZeroItemId,
                                "quantity", 5,
                                "unitCode", "kg",
                                "unitCost", 100
                        ))))
                .andExpect(status().isCreated());

        // Create FINISHED_GOOD product with 200g default + 500g pack size -> pack-size stock isolation
        String prodResp = mockMvc.perform(post("/api/products")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sku": "SKU-P5-%s",
                                  "name": "Pack Isolation Mixture %s",
                                  "category": "Traditional Snacks",
                                  "productType": "FINISHED_GOOD",
                                  "hsnCode": "21069099",
                                  "gstRate": 12,
                                  "baseSellingPrice": 60,
                                  "unitCode": "packet",
                                  "packWeightGrams": 200,
                                  "packetsPerCarton": 20,
                                  "reorderLevel": 10
                                }
                                """.formatted(suffix, suffix)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long productId = objectMapper.readTree(prodResp).path("data").path("id").asLong();

        mockMvc.perform(post("/api/products/" + productId + "/pack-sizes")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"packLabel": "500 g", "netWeightGrams": 500, "unitCode": "packet", "packetsPerCarton": 10, "sellingPrice": 140.00}
                                """))
                .andExpect(status().isCreated());

        JsonNode summaryRes = objectMapper.readTree(mockMvc.perform(get("/api/inventory/summary")
                        .param("itemType", "FINISHED_GOOD")
                        .param("search", "Pack Isolation Mixture " + suffix)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).path("data");

        assertEquals(2, summaryRes.size(), "Each active pack size must have an isolated inventory balance");
        long pack200Id = summaryRes.get(0).path("inventoryItemId").asLong();
        long pack500Id = summaryRes.get(1).path("inventoryItemId").asLong();
        assertNotEquals(pack200Id, pack500Id);

        // Increase 200g pack by 12 packet -> 500g pack must stay at 0
        mockMvc.perform(post("/api/inventory/adjustments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "inventoryItemId", pack200Id,
                                "adjustmentType", "INCREASE",
                                "quantity", 12,
                                "unitCode", "packet",
                                "reasonCode", "FOUND_STOCK",
                                "reason", "Opening pack count"
                        ))))
                .andExpect(status().isCreated());

        assertEquals(0, new BigDecimal("12.0000").compareTo(stockBalanceRepository.findById(pack200Id).orElseThrow().getQuantityOnHand()));
        assertEquals(0, BigDecimal.ZERO.compareTo(stockBalanceRepository.findById(pack500Id).orElseThrow().getQuantityOnHand()));

        // Alerts with outOfStockOnly=true include RM-OUT, exclude RM-LOW (5 kg > 0)
        mockMvc.perform(get("/api/inventory/alerts")
                        .param("itemType", "RAW_MATERIAL")
                        .param("outOfStockOnly", "true")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].code", hasItem("RM-OUT-" + suffix)))
                .andExpect(jsonPath("$.data[*].code", not(hasItem("RM-LOW-" + suffix))));

        // Alerts without outOfStockOnly include RM-LOW too
        mockMvc.perform(get("/api/inventory/alerts")
                        .param("itemType", "RAW_MATERIAL")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].code", hasItem("RM-LOW-" + suffix)));

        // Deactivate product -> its finished good pack-size items are excluded from low-stock alerts
        mockMvc.perform(patch("/api/products/" + productId + "/status?active=false")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/inventory/alerts")
                        .param("itemType", "FINISHED_GOOD")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].productId", not(hasItem((int) productId))));
        assertTrue(inactiveItemId > 0);
    }

    @Test
    void concurrentPurchaseReceiptsAndAdjustmentsPreventDoubleReceiveAndLostUpdates() throws Exception {
        String adminToken = login("admin");
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        long supplierId = createSupplier(adminToken, suffix);
        long itemId = createInventoryItem(adminToken, "RM-CONC-" + suffix, "Concurrent Oil " + suffix, "RAW_MATERIAL", "litre", "5");

        // 1. Two threads racing to receive the SAME draft PO -> exactly 1 succeeds, 1 fails cleanly
        String poSameResp = mockMvc.perform(post("/api/purchases")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "supplierId", supplierId,
                                "supplierInvoiceNo", "SINV-RACE-" + suffix,
                                "receiveImmediately", false,
                                "items", List.of(Map.of("inventoryItemId", itemId, "quantity", 20, "unitCode", "litre", "unitRate", 120.00))
                        ))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long racePoId = objectMapper.readTree(poSameResp).path("data").path("id").asLong();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger sameSuccess = new AtomicInteger();
        AtomicInteger sameFailure = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();

        for (int t = 0; t < 2; t++) {
            futures.add(pool.submit(() -> {
                SecurityContext ctx = SecurityContextHolder.createEmptyContext();
                ctx.setAuthentication(new UsernamePasswordAuthenticationToken(
                        "admin", null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
                SecurityContextHolder.setContext(ctx);
                ready.countDown();
                try {
                    start.await(5, TimeUnit.SECONDS);
                    purchaseService.receivePurchase(racePoId);
                    sameSuccess.incrementAndGet();
                } catch (Exception ex) {
                    sameFailure.incrementAndGet();
                } finally {
                    SecurityContextHolder.clearContext();
                }
            }));
        }
        assertTrue(ready.await(5, TimeUnit.SECONDS));
        start.countDown();
        for (Future<?> f : futures) {
            f.get(10, TimeUnit.SECONDS);
        }

        assertEquals(1, sameSuccess.get(), "Exactly one thread must receive the draft PO");
        assertEquals(1, sameFailure.get(), "Concurrent duplicate receive must be rejected");
        StockBalance afterRace = stockBalanceRepository.findById(itemId).orElseThrow();
        assertEquals(0, new BigDecimal("20.0000").compareTo(afterRace.getQuantityOnHand()));
        assertEquals(1, stockLedgerRepository.findByInventoryItemIdOrderByTransactionDateAscIdAsc(itemId).size());

        // 2. Two threads racing to receive TWO DIFFERENT POs on the same inventory item (+30 L @ 140, +50 L @ 150)
        long poAId = createDraftPo(adminToken, supplierId, "SINV-A-" + suffix, itemId, 30, 140);
        long poBId = createDraftPo(adminToken, supplierId, "SINV-B-" + suffix, itemId, 50, 150);

        CountDownLatch ready2 = new CountDownLatch(2);
        CountDownLatch start2 = new CountDownLatch(1);
        List<Future<?>> futures2 = new ArrayList<>();
        for (long targetPo : List.of(poAId, poBId)) {
            futures2.add(pool.submit(() -> {
                SecurityContext ctx = SecurityContextHolder.createEmptyContext();
                ctx.setAuthentication(new UsernamePasswordAuthenticationToken(
                        "admin", null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
                SecurityContextHolder.setContext(ctx);
                ready2.countDown();
                try {
                    start2.await(5, TimeUnit.SECONDS);
                    purchaseService.receivePurchase(targetPo);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            }));
        }
        assertTrue(ready2.await(5, TimeUnit.SECONDS));
        start2.countDown();
        for (Future<?> f : futures2) {
            f.get(10, TimeUnit.SECONDS);
        }
        // Total must be 20 + 30 + 50 = 100 L; Total value = 2400 + 4200 + 7500 = 14100.00; zero lost updates
        StockBalance afterMulti = stockBalanceRepository.findById(itemId).orElseThrow();
        assertEquals(0, new BigDecimal("100.0000").compareTo(afterMulti.getQuantityOnHand()));
        assertEquals(0, new BigDecimal("14100.00").compareTo(afterMulti.getTotalValue()));

        // 3. Two threads racing concurrent stock adjustments (+5 litre and -2 litre) -> net 103.0000 L, zero lost updates
        CountDownLatch ready3 = new CountDownLatch(2);
        CountDownLatch start3 = new CountDownLatch(1);
        List<Future<?>> futures3 = new ArrayList<>();
        for (String[] op : List.of(new String[]{"INCREASE", "5", "FOUND_STOCK"}, new String[]{"DECREASE", "2", "DAMAGE"})) {
            futures3.add(pool.submit(() -> {
                SecurityContext ctx = SecurityContextHolder.createEmptyContext();
                ctx.setAuthentication(new UsernamePasswordAuthenticationToken(
                        "admin", null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
                SecurityContextHolder.setContext(ctx);
                ready3.countDown();
                try {
                    start3.await(5, TimeUnit.SECONDS);
                    inventoryService.recordAdjustment(new InventoryDtos.CreateAdjustmentRequest(
                            itemId, op[0], new BigDecimal(op[1]), "litre",
                            "Concurrent adjustment " + op[0], LocalDate.now(), op[2], "thread test"
                    ));
                } catch (Exception e) {
                    throw new RuntimeException(e);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            }));
        }
        assertTrue(ready3.await(5, TimeUnit.SECONDS));
        start3.countDown();
        for (Future<?> f : futures3) {
            f.get(10, TimeUnit.SECONDS);
        }
        pool.shutdown();

        StockBalance afterAdj = stockBalanceRepository.findById(itemId).orElseThrow();
        assertEquals(0, new BigDecimal("103.0000").compareTo(afterAdj.getQuantityOnHand()));
        var rec = inventoryService.reconcileStock().stream()
                .filter(r -> r.inventoryItemId().equals(itemId))
                .findFirst().orElseThrow();
        assertTrue(rec.reconciled());
    }

    private long createDraftPo(String adminToken, long supplierId, String invNo, long itemId, double qty, double rate) throws Exception {
        String resp = mockMvc.perform(post("/api/purchases")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "supplierId", supplierId,
                                "supplierInvoiceNo", invNo,
                                "receiveImmediately", false,
                                "items", List.of(Map.of("inventoryItemId", itemId, "quantity", qty, "unitCode", "litre", "unitRate", rate))
                        ))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(resp).path("data").path("id").asLong();
    }
}
