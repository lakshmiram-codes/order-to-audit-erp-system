package com.factory.orderaudit;

import com.factory.orderaudit.audit.AuditLog;
import com.factory.orderaudit.audit.AuditLogRepository;
import com.factory.orderaudit.inventory.*;
import com.factory.orderaudit.production.ProductionDtos.CompleteProductionRequest;
import com.factory.orderaudit.production.ProductionRun;
import com.factory.orderaudit.production.ProductionRunRepository;
import com.factory.orderaudit.production.ProductionService;
import com.factory.orderaudit.user.User;
import com.factory.orderaudit.user.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ProductionManagementIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private StockBalanceRepository stockBalanceRepository;

    @Autowired
    private StockLedgerRepository stockLedgerRepository;

    @Autowired
    private InventoryService inventoryService;

    @Autowired
    private ProductionService productionService;

    @Autowired
    private ProductionRunRepository productionRunRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Autowired
    private UserRepository userRepository;

    private String login(String username) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of("username", username, "password", "Password@123"));
        String resp = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(resp).path("data").path("token").asText();
    }

    private JsonNode createProduct(String adminToken, String sku, String name) throws Exception {
        String payload = objectMapper.writeValueAsString(Map.ofEntries(
                Map.entry("sku", sku),
                Map.entry("name", name),
                Map.entry("category", "Traditional Snacks"),
                Map.entry("productType", "FINISHED_GOOD"),
                Map.entry("hsnCode", "19059090"),
                Map.entry("gstRate", 5),
                Map.entry("baseSellingPrice", 50),
                Map.entry("unitCode", "packet"),
                Map.entry("packWeightGrams", 200),
                Map.entry("packetsPerCarton", 20),
                Map.entry("reorderLevel", 10)
        ));
        String resp = mockMvc.perform(post("/api/products")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(resp).path("data");
    }

    private long createMaterialWithOpening(String adminToken, String code, String name, String type,
                                            String unit, double qty, double cost) throws Exception {
        String resp = mockMvc.perform(post("/api/inventory/items")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", code, "name", name, "itemType", type, "unitCode", unit, "reorderLevel", 5
                        ))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long itemId = objectMapper.readTree(resp).path("data").path("id").asLong();

        if (qty > 0) {
            mockMvc.perform(post("/api/inventory/opening-stock")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "inventoryItemId", itemId, "quantity", qty, "unitCode", unit, "unitCost", cost
                            ))))
                    .andExpect(status().isCreated());
        }
        return itemId;
    }

    @Test
    void executesFullPhase7BenchmarkProductionLifecycleAndExactBalances() throws Exception {
        String adminToken = login("admin");
        String supervisorToken = login("supervisor");
        String auditorToken = login("auditor");
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();

        // Setup isolated benchmark equivalent product, pack size, supplier, opening stock & purchase
        JsonNode prod = createProduct(adminToken, "MRK-P7-" + suffix, "Murukku P7 " + suffix);
        long prodId = prod.path("id").asLong();
        long pack200Id = prod.path("packSizes").get(0).path("id").asLong();

        // Locate FG inventory item for this product/pack and add 50 packets opening stock
        JsonNode fgSummary = objectMapper.readTree(mockMvc.perform(get("/api/inventory/summary")
                        .param("itemType", "FINISHED_GOOD")
                        .param("search", "Murukku P7 " + suffix)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).path("data");
        long fgItemId = fgSummary.get(0).path("inventoryItemId").asLong();
        mockMvc.perform(post("/api/inventory/opening-stock")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "inventoryItemId", fgItemId, "quantity", 50, "unitCode", "packet", "unitCost", 30
                        ))))
                .andExpect(status().isCreated());

        long flourId = createMaterialWithOpening(adminToken, "RM-FL-" + suffix, "Flour " + suffix, "RAW_MATERIAL", "kg", 100, 42);
        long oilId = createMaterialWithOpening(adminToken, "RM-OL-" + suffix, "Oil " + suffix, "RAW_MATERIAL", "litre", 30, 140);
        long spiceId = createMaterialWithOpening(adminToken, "RM-SP-" + suffix, "Spice " + suffix, "RAW_MATERIAL", "kg", 5, 200);
        long pouchId = createMaterialWithOpening(adminToken, "PKG-PC-" + suffix, "Pouches " + suffix, "PACKAGING_MATERIAL", "piece", 500, 2.5);
        long cartonId = createMaterialWithOpening(adminToken, "PKG-CT-" + suffix, "Cartons " + suffix, "PACKAGING_MATERIAL", "piece", 30, 15);

        // Supplier + Phase 5 purchase 60 kg Flour @ 45 => 160 kg flour
        String supResp = mockMvc.perform(post("/api/suppliers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "SUP-P7-" + suffix, "name", "Mills " + suffix,
                                "state", "Tamil Nadu", "stateCode", "33", "supplierCategory", "RAW_MATERIAL"
                        ))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long supplierId = objectMapper.readTree(supResp).path("data").path("id").asLong();

        mockMvc.perform(post("/api/purchases")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "supplierId", supplierId,
                                "receiveImmediately", true,
                                "items", List.of(Map.of("inventoryItemId", flourId, "quantity", 60, "unitCode", "kg", "unitRate", 45))
                        ))))
                .andExpect(status().isCreated());

        // Create & Activate BOM v1 (200 packets)
        String bomResp = mockMvc.perform(post("/api/boms")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "bomCode", "BOM-P7-" + suffix,
                                "productId", prodId,
                                "packSizeId", pack200Id,
                                "expectedOutputQty", 200,
                                "outputUnitCode", "packet",
                                "activateImmediately", true,
                                "items", List.of(
                                        Map.of("inventoryItemId", flourId, "standardQty", 40, "unitCode", "kg", "packagingRule", "BOM_PROPORTIONAL"),
                                        Map.of("inventoryItemId", oilId, "standardQty", 10, "unitCode", "litre", "packagingRule", "BOM_PROPORTIONAL"),
                                        Map.of("inventoryItemId", spiceId, "standardQty", 1.2, "unitCode", "kg", "packagingRule", "BOM_PROPORTIONAL"),
                                        Map.of("inventoryItemId", pouchId, "standardQty", 200, "unitCode", "piece", "packagingRule", "UNIT_PACK"),
                                        Map.of("inventoryItemId", cartonId, "standardQty", 10, "unitCode", "piece", "packagingRule", "OUTER_CARTON")
                                )
                        ))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long bomV1Id = objectMapper.readTree(bomResp).path("data").path("id").asLong();

        // Step 1: Create PLANNED Production Run (200 packets)
        String createRunResp = mockMvc.perform(post("/api/production")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "productId", prodId,
                                "packSizeId", pack200Id,
                                "bomId", bomV1Id,
                                "plannedOutputQty", 200,
                                "initialStatus", "PLANNED",
                                "notes", "Phase 7 benchmark batch"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("PLANNED"))
                .andExpect(jsonPath("$.data.bomVersion").value(1))
                .andExpect(jsonPath("$.data.expectedOutputQty").value(200))
                .andReturn().getResponse().getContentAsString();
        long runId = objectMapper.readTree(createRunResp).path("data").path("id").asLong();

        // Step 2: Availability check
        mockMvc.perform(get("/api/production/" + runId + "/availability")
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.allSufficient").value(true));

        // Step 3: Start production -> IN_PROGRESS + issues all 5 planned materials
        mockMvc.perform(post("/api/production/" + runId + "/start")
                        .header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("IN_PROGRESS"));

        // Duplicate start & post-start draft edit rejected
        mockMvc.perform(post("/api/production/" + runId + "/start")
                        .header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/api/production/" + runId)
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "productId", prodId, "bomId", bomV1Id, "plannedOutputQty", 300
                        ))))
                .andExpect(status().isBadRequest());

        // Changing active BOM to v2 must NOT affect in-progress run's v1 BOM snapshot
        String bomV2Resp = mockMvc.perform(post("/api/boms/" + bomV1Id + "/create-version")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"v2 test\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long bomV2Id = objectMapper.readTree(bomV2Resp).path("data").path("id").asLong();
        mockMvc.perform(put("/api/boms/" + bomV2Id)
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "productId", prodId,
                                "packSizeId", pack200Id,
                                "expectedOutputQty", 200,
                                "items", List.of(Map.of("inventoryItemId", flourId, "standardQty", 99, "unitCode", "kg"))
                        ))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/boms/" + bomV2Id + "/activate")
                        .header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/production/" + runId)
                        .header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.bomVersion").value(1))
                .andExpect(jsonPath("$.data.materialIssues.length()").value(5));

        // Step 4: Record Actual Material Consumption
        // Flour 40, Oil 10.5 (over-consumed by 0.5), Spice 1.2, Pouches 194 (6 damaged inside 194, 6 returned), Cartons 9 (1 returned)
        mockMvc.perform(put("/api/production/" + runId + "/materials/actual")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "items", List.of(
                                        Map.of("inventoryItemId", flourId, "actualConsumedQty", 40, "wastageQty", 0, "returnedQty", 0, "unitCode", "kg"),
                                        Map.of("inventoryItemId", oilId, "actualConsumedQty", 10.5, "wastageQty", 0, "returnedQty", 0, "unitCode", "litre"),
                                        Map.of("inventoryItemId", spiceId, "actualConsumedQty", 1.2, "wastageQty", 0, "returnedQty", 0, "unitCode", "kg"),
                                        Map.of("inventoryItemId", pouchId, "actualConsumedQty", 194, "wastageQty", 6, "returnedQty", 6, "unitCode", "piece"),
                                        Map.of("inventoryItemId", cartonId, "actualConsumedQty", 9, "wastageQty", 0, "returnedQty", 1, "unitCode", "piece")
                                )
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.actualsRecorded").value(true));

        // Step 5: Record Output: 188 good + 4 rejected packets (FG stock stays 50 until complete)
        mockMvc.perform(put("/api/production/" + runId + "/output")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "goodOutputQty", 188,
                                "rejectedOutputQty", 4,
                                "unitCode", "packet",
                                "remarks", "188 good packed, 4 rejected"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.actualGoodOutput").value(188));
        assertEquals(0, new BigDecimal("50.0000").compareTo(stockBalanceRepository.findById(fgItemId).orElseThrow().getQuantityOnHand()));

        // Step 6: Complete production atomically
        mockMvc.perform(post("/api/production/" + runId + "/complete")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"completionNotes\":\"Shift 1 completed\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));

        // Duplicate completion and post-completion actual edits rejected
        mockMvc.perform(post("/api/production/" + runId + "/complete")
                        .header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/api/production/" + runId + "/materials/actual")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "items", List.of(Map.of("inventoryItemId", flourId, "actualConsumedQty", 40, "returnedQty", 0))
                        ))))
                .andExpect(status().isBadRequest());

        // Mandatory Benchmark Post-Production Balances (NO hardcoded values; read directly from PostgreSQL)
        assertEquals(0, new BigDecimal("120.0000").compareTo(stockBalanceRepository.findById(flourId).orElseThrow().getQuantityOnHand()));
        assertEquals(0, new BigDecimal("19.5000").compareTo(stockBalanceRepository.findById(oilId).orElseThrow().getQuantityOnHand()));
        assertEquals(0, new BigDecimal("3.8000").compareTo(stockBalanceRepository.findById(spiceId).orElseThrow().getQuantityOnHand()));
        assertEquals(0, new BigDecimal("306.0000").compareTo(stockBalanceRepository.findById(pouchId).orElseThrow().getQuantityOnHand()));
        assertEquals(0, new BigDecimal("21.0000").compareTo(stockBalanceRepository.findById(cartonId).orElseThrow().getQuantityOnHand()));
        // Rejected output (4) is NOT added to sellable FG inventory: 50 + 188 = 238 packets
        assertEquals(0, new BigDecimal("238.0000").compareTo(stockBalanceRepository.findById(fgItemId).orElseThrow().getQuantityOnHand()));

        // Balance vs ledger reconciliation must have zero discrepancies
        for (long idCheck : List.of(flourId, oilId, spiceId, pouchId, cartonId, fgItemId)) {
            var rec = inventoryService.reconcileStock().stream()
                    .filter(r -> r.inventoryItemId().equals(idCheck))
                    .findFirst().orElseThrow();
            assertTrue(rec.reconciled(), "Reconciliation mismatch for item " + idCheck);
        }

        // Verify Variance Report & Benchmark Percentages
        String varResp = mockMvc.perform(get("/api/production/" + runId + "/variance")
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.yieldVariancePct").value(-6.0))
                .andExpect(jsonPath("$.data.yieldStatus").value("ABOVE_TOLERANCE"))
                .andExpect(jsonPath("$.data.outputShortfallQty").value(12))
                .andExpect(jsonPath("$.data.tolerancePct").value(3.0))
                .andReturn().getResponse().getContentAsString();

        JsonNode matVars = objectMapper.readTree(varResp).path("data").path("materials");
        Map<Long, JsonNode> varById = new HashMap<>();
        for (JsonNode mv : matVars) {
            varById.put(mv.path("inventoryItemId").asLong(), mv);
        }
        assertEquals(0, new BigDecimal("0.00").compareTo(new BigDecimal(varById.get(flourId).path("variancePct").asText())));
        assertEquals("WITHIN_TOLERANCE", varById.get(flourId).path("varianceStatus").asText());
        assertEquals(0, new BigDecimal("5.00").compareTo(new BigDecimal(varById.get(oilId).path("variancePct").asText())));
        assertEquals("ABOVE_TOLERANCE", varById.get(oilId).path("varianceStatus").asText());
        assertEquals(0, new BigDecimal("-3.00").compareTo(new BigDecimal(varById.get(pouchId).path("variancePct").asText())));
        assertEquals("WITHIN_TOLERANCE", varById.get(pouchId).path("varianceStatus").asText());
        assertEquals(0, new BigDecimal("-10.00").compareTo(new BigDecimal(varById.get(cartonId).path("variancePct").asText())));
        assertEquals("ABOVE_TOLERANCE", varById.get(cartonId).path("varianceStatus").asText());

        // Verify ledger traceability & audit events
        mockMvc.perform(get("/api/production/" + runId + "/ledger")
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].transactionType", hasItem("PRODUCTION_ISSUE")))
                .andExpect(jsonPath("$.data[*].transactionType", hasItem("PRODUCTION_RETURN")))
                .andExpect(jsonPath("$.data[*].transactionType", hasItem("PRODUCTION_OUTPUT")));

        List<String> actions = auditLogRepository.findByEntityTypeOrderByCreatedAtDescIdDesc("PRODUCTION_RUN", PageRequest.of(0, 50))
                .getContent().stream().map(AuditLog::getAction).toList();
        assertTrue(actions.containsAll(List.of(
                "PRODUCTION_CREATED", "PRODUCTION_STARTED", "PRODUCTION_MATERIAL_ISSUED",
                "PRODUCTION_ACTUALS_RECORDED", "PRODUCTION_OUTPUT_RECORDED", "PRODUCTION_COMPLETED"
        )));
    }

    @Test
    void validatesBomPackShortageAtomicRollbackReturnedLimitsAndCancellationReversal() throws Exception {
        String adminToken = login("admin");
        String supervisorToken = login("supervisor");
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();

        JsonNode prod = createProduct(adminToken, "VAL-P7-" + suffix, "Mixture P7 " + suffix);
        long prodId = prod.path("id").asLong();
        long packId = prod.path("packSizes").get(0).path("id").asLong();
        JsonNode otherProd = createProduct(adminToken, "OTH-P7-" + suffix, "Other P7 " + suffix);
        long otherPackId = otherProd.path("packSizes").get(0).path("id").asLong();

        long rawAId = createMaterialWithOpening(adminToken, "RM-VA-" + suffix, "Raw A " + suffix, "RAW_MATERIAL", "kg", 50, 40);
        long rawBId = createMaterialWithOpening(adminToken, "RM-VB-" + suffix, "Raw B " + suffix, "RAW_MATERIAL", "kg", 2, 100);

        // Inactive DRAFT BOM rejected
        String draftBomResp = mockMvc.perform(post("/api/boms")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "bomCode", "BOM-INACT-" + suffix,
                                "productId", prodId,
                                "packSizeId", packId,
                                "expectedOutputQty", 100,
                                "items", List.of(Map.of("inventoryItemId", rawAId, "standardQty", 10, "unitCode", "kg"))
                        ))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long draftBomId = objectMapper.readTree(draftBomResp).path("data").path("id").asLong();

        mockMvc.perform(post("/api/production")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "productId", prodId, "bomId", draftBomId, "plannedOutputQty", 100
                        ))))
                .andExpect(status().isBadRequest());

        // Active BOM with 2 materials (10 kg A + 5 kg B -> B has only 2 kg in stock => shortage 3 kg)
        String activeBomResp = mockMvc.perform(post("/api/boms")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "bomCode", "BOM-VAL-" + suffix,
                                "productId", prodId,
                                "packSizeId", packId,
                                "expectedOutputQty", 100,
                                "activateImmediately", true,
                                "items", List.of(
                                        Map.of("inventoryItemId", rawAId, "standardQty", 10, "unitCode", "kg"),
                                        Map.of("inventoryItemId", rawBId, "standardQty", 5, "unitCode", "kg")
                                )
                        ))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long activeBomId = objectMapper.readTree(activeBomResp).path("data").path("id").asLong();

        // Cross-product pack size rejected
        mockMvc.perform(post("/api/production")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "productId", prodId, "packSizeId", otherPackId, "bomId", activeBomId, "plannedOutputQty", 100
                        ))))
                .andExpect(status().isBadRequest());

        // Create run for 100 pkts -> Raw B is short by 3 kg -> Start blocked with 409 and Raw A untouched (stays 50)
        long runShortId = objectMapper.readTree(mockMvc.perform(post("/api/production")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "productId", prodId, "packSizeId", packId, "bomId", activeBomId, "plannedOutputQty", 100
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .path("data").path("id").asLong();

        mockMvc.perform(get("/api/production/" + runShortId + "/availability")
                        .header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.allSufficient").value(false));

        mockMvc.perform(post("/api/production/" + runShortId + "/start")
                        .header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isConflict());

        assertEquals(0, new BigDecimal("50.0000").compareTo(stockBalanceRepository.findById(rawAId).orElseThrow().getQuantityOnHand()));

        // Edit draft to 20 pkts (needs 2 kg A, 1 kg B) -> Start succeeds (A=48, B=1) -> reject returned > issued -> Cancel reverses stock back to A=50, B=2
        mockMvc.perform(put("/api/production/" + runShortId)
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "productId", prodId, "packSizeId", packId, "bomId", activeBomId, "plannedOutputQty", 20
                        ))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/production/" + runShortId + "/start")
                        .header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isOk());

        assertEquals(0, new BigDecimal("48.0000").compareTo(stockBalanceRepository.findById(rawAId).orElseThrow().getQuantityOnHand()));

        // Returned > issued rejected
        mockMvc.perform(put("/api/production/" + runShortId + "/materials/actual")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "items", List.of(
                                        Map.of("inventoryItemId", rawAId, "actualConsumedQty", 1, "returnedQty", 99),
                                        Map.of("inventoryItemId", rawBId, "actualConsumedQty", 1, "returnedQty", 0)
                                )
                        ))))
                .andExpect(status().isBadRequest());

        // Cancel IN_PROGRESS run -> reverses all issued materials via STOCK_REVERSAL
        mockMvc.perform(post("/api/production/" + runShortId + "/cancel")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Power outage\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"));

        assertEquals(0, new BigDecimal("50.0000").compareTo(stockBalanceRepository.findById(rawAId).orElseThrow().getQuantityOnHand()));
        assertEquals(0, new BigDecimal("2.0000").compareTo(stockBalanceRepository.findById(rawBId).orElseThrow().getQuantityOnHand()));
    }

    @Test
    void protectsAgainstConcurrentDoubleStartDoubleCompleteAndOverIssue() throws Exception {
        String adminToken = login("admin");
        String supervisorToken = login("supervisor");
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();

        JsonNode prod = createProduct(adminToken, "CNC-P7-" + suffix, "Conc P7 " + suffix);
        long prodId = prod.path("id").asLong();
        long packId = prod.path("packSizes").get(0).path("id").asLong();
        long rawId = createMaterialWithOpening(adminToken, "RM-CN-" + suffix, "Conc Raw " + suffix, "RAW_MATERIAL", "kg", 15, 50);

        String bomResp = mockMvc.perform(post("/api/boms")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "productId", prodId, "packSizeId", packId, "expectedOutputQty", 100, "activateImmediately", true,
                                "items", List.of(Map.of("inventoryItemId", rawId, "standardQty", 10, "unitCode", "kg"))
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long bomId = objectMapper.readTree(bomResp).path("data").path("id").asLong();

        // Two planned runs needing 10 kg each when stock is 15 kg -> at most ONE can start!
        long run1 = createPlannedRun(supervisorToken, prodId, packId, bomId, 100);
        long run2 = createPlannedRun(supervisorToken, prodId, packId, bomId, 100);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger startOk = new AtomicInteger();
        AtomicInteger startFail = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();

        for (long targetRun : List.of(run1, run2)) {
            futures.add(pool.submit(() -> {
                SecurityContext ctx = SecurityContextHolder.createEmptyContext();
                ctx.setAuthentication(new UsernamePasswordAuthenticationToken(
                        "supervisor", null, List.of(new SimpleGrantedAuthority("ROLE_PRODUCTION_SUPERVISOR"))));
                SecurityContextHolder.setContext(ctx);
                ready.countDown();
                try {
                    start.await(5, TimeUnit.SECONDS);
                    productionService.startProduction(targetRun);
                    startOk.incrementAndGet();
                } catch (Exception e) {
                    startFail.incrementAndGet();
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

        assertEquals(1, startOk.get());
        assertEquals(1, startFail.get());
        assertEquals(0, new BigDecimal("5.0000").compareTo(stockBalanceRepository.findById(rawId).orElseThrow().getQuantityOnHand()));

        // Determine whichever run started, record actuals & output, then race two threads to complete it -> strictly 1 completes
        long startedRunId = stockLedgerRepository.findBySourceDocOrderByIdAsc("PRODUCTION_RUN", run1).isEmpty() ? run2 : run1;
        mockMvc.perform(put("/api/production/" + startedRunId + "/materials/actual")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "items", List.of(Map.of("inventoryItemId", rawId, "actualConsumedQty", 10, "returnedQty", 0))
                        ))))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/production/" + startedRunId + "/output")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"goodOutputQty\":100,\"rejectedOutputQty\":0}"))
                .andExpect(status().isOk());

        CountDownLatch ready2 = new CountDownLatch(2);
        CountDownLatch start2 = new CountDownLatch(1);
        AtomicInteger compOk = new AtomicInteger();
        AtomicInteger compFail = new AtomicInteger();
        List<Future<?>> futures2 = new ArrayList<>();
        for (int t = 0; t < 2; t++) {
            futures2.add(pool.submit(() -> {
                SecurityContext ctx = SecurityContextHolder.createEmptyContext();
                ctx.setAuthentication(new UsernamePasswordAuthenticationToken(
                        "supervisor", null, List.of(new SimpleGrantedAuthority("ROLE_PRODUCTION_SUPERVISOR"))));
                SecurityContextHolder.setContext(ctx);
                ready2.countDown();
                try {
                    start2.await(5, TimeUnit.SECONDS);
                    productionService.completeProduction(startedRunId, new CompleteProductionRequest("conc"));
                    compOk.incrementAndGet();
                } catch (Exception e) {
                    compFail.incrementAndGet();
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
        pool.shutdown();

        assertEquals(1, compOk.get());
        assertEquals(1, compFail.get());
    }

    @Test
    void enforcesAllFiveRolesAndAuditorReadOnlyOnProductionEndpoints() throws Exception {
        String adminToken = login("admin");
        String supervisorToken = login("supervisor");
        String ownerToken = login("owner");
        String auditorToken = login("auditor");
        String salesmanToken = login("salesman_a");
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();

        JsonNode prod = createProduct(adminToken, "RBAC-P7-" + suffix, "RBAC P7 " + suffix);
        long prodId = prod.path("id").asLong();
        long packId = prod.path("packSizes").get(0).path("id").asLong();
        long rawId = createMaterialWithOpening(adminToken, "RM-RB7-" + suffix, "RBAC Raw " + suffix, "RAW_MATERIAL", "kg", 20, 40);

        long bomId = objectMapper.readTree(mockMvc.perform(post("/api/boms")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "productId", prodId, "packSizeId", packId, "expectedOutputQty", 100, "activateImmediately", true,
                                "items", List.of(Map.of("inventoryItemId", rawId, "standardQty", 10, "unitCode", "kg"))
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .path("data").path("id").asLong();

        long runId = createPlannedRun(supervisorToken, prodId, packId, bomId, 100);
        String runBody = objectMapper.writeValueAsString(Map.of(
                "productId", prodId, "packSizeId", packId, "bomId", bomId, "plannedOutputQty", 100
        ));

        // Unauthenticated -> 401
        mockMvc.perform(get("/api/production")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/production").contentType(MediaType.APPLICATION_JSON).content(runBody))
                .andExpect(status().isUnauthorized());

        // Read allowed for ADMIN, PRODUCTION_SUPERVISOR, OWNER, ACCOUNTANT_AUDITOR; SALESMAN -> 403
        for (String tok : List.of(adminToken, supervisorToken, ownerToken, auditorToken)) {
            mockMvc.perform(get("/api/production").header("Authorization", "Bearer " + tok)).andExpect(status().isOk());
            mockMvc.perform(get("/api/production/" + runId).header("Authorization", "Bearer " + tok)).andExpect(status().isOk());
            mockMvc.perform(get("/api/production/" + runId + "/availability").header("Authorization", "Bearer " + tok)).andExpect(status().isOk());
            mockMvc.perform(get("/api/production/" + runId + "/variance").header("Authorization", "Bearer " + tok)).andExpect(status().isOk());
            mockMvc.perform(get("/api/production/" + runId + "/ledger").header("Authorization", "Bearer " + tok)).andExpect(status().isOk());
        }

        mockMvc.perform(get("/api/production").header("Authorization", "Bearer " + salesmanToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/production/" + runId).header("Authorization", "Bearer " + salesmanToken)).andExpect(status().isForbidden());

        // Writes forbidden for OWNER, ACCOUNTANT_AUDITOR, and SALESMAN
        for (String tok : List.of(ownerToken, auditorToken, salesmanToken)) {
            mockMvc.perform(post("/api/production").header("Authorization", "Bearer " + tok)
                    .contentType(MediaType.APPLICATION_JSON).content(runBody)).andExpect(status().isForbidden());
            mockMvc.perform(put("/api/production/" + runId).header("Authorization", "Bearer " + tok)
                    .contentType(MediaType.APPLICATION_JSON).content(runBody)).andExpect(status().isForbidden());
            mockMvc.perform(post("/api/production/" + runId + "/start").header("Authorization", "Bearer " + tok))
                    .andExpect(status().isForbidden());
            mockMvc.perform(put("/api/production/" + runId + "/materials/actual").header("Authorization", "Bearer " + tok)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"items\":[{\"inventoryItemId\":" + rawId + ",\"actualConsumedQty\":10}]}")).andExpect(status().isForbidden());
            mockMvc.perform(put("/api/production/" + runId + "/output").header("Authorization", "Bearer " + tok)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"goodOutputQty\":100}")).andExpect(status().isForbidden());
            mockMvc.perform(post("/api/production/" + runId + "/complete").header("Authorization", "Bearer " + tok))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/production/" + runId + "/cancel").header("Authorization", "Bearer " + tok))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void enforcesCompleteActualsSafeCancellationUnitCostPrecisionLegacyGuardAndZeroVariance() throws Exception {
        String adminToken = login("admin");
        String supervisorToken = login("supervisor");
        String auditorToken = login("auditor");
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();

        JsonNode prod = createProduct(adminToken, "AUD-P7-" + suffix, "Audit P7 " + suffix);
        long prodId = prod.path("id").asLong();
        long packId = prod.path("packSizes").get(0).path("id").asLong();

        // Inventory base units: kg (₹42/kg), litre (₹140/L), piece (₹2.50/pc)
        long flourKgId = createMaterialWithOpening(adminToken, "RM-AKG-" + suffix, "Audit Flour " + suffix, "RAW_MATERIAL", "kg", 10, 42);
        long oilLitreId = createMaterialWithOpening(adminToken, "RM-ALTR-" + suffix, "Audit Oil " + suffix, "RAW_MATERIAL", "litre", 5, 140);
        long pouchPcId = createMaterialWithOpening(adminToken, "PKG-APC-" + suffix, "Audit Pouch " + suffix, "PACKAGING_MATERIAL", "piece", 200, 2.5);

        // BOM uses sub-units g and ml alongside base unit piece to test Fix 3 return & reversal valuation:
        // Planned: 1000 g Flour (1 kg), 500 ml Oil (0.5 L), 100 piece Pouches
        long bomId = objectMapper.readTree(mockMvc.perform(post("/api/boms")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "productId", prodId, "packSizeId", packId, "expectedOutputQty", 100, "activateImmediately", true,
                                "items", List.of(
                                        Map.of("inventoryItemId", flourKgId, "standardQty", 1000, "unitCode", "g", "packagingRule", "BOM_PROPORTIONAL"),
                                        Map.of("inventoryItemId", oilLitreId, "standardQty", 500, "unitCode", "ml", "packagingRule", "BOM_PROPORTIONAL"),
                                        Map.of("inventoryItemId", pouchPcId, "standardQty", 100, "unitCode", "piece", "packagingRule", "UNIT_PACK")
                                )
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .path("data").path("id").asLong();

        // -----------------------------------------------------------------
        // FIX 4 & FIX 2 PART A: PLANNED run -> legacy routes blocked; start & cancel before actuals preserves ₹ exactness
        // -----------------------------------------------------------------
        long cancelRunId = createPlannedRun(supervisorToken, prodId, packId, bomId, 100);

        // PLANNED run cannot be bypassed via legacy issue-materials on either /api/production or /api/production-runs
        mockMvc.perform(post("/api/production-runs/" + cancelRunId + "/issue-materials")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("items", List.of(
                                Map.of("inventoryItemId", flourKgId, "issuedQty", 1, "unitCode", "kg")
                        )))))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/production/" + cancelRunId + "/issue-materials")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("items", List.of(
                                Map.of("inventoryItemId", flourKgId, "issuedQty", 1, "unitCode", "kg")
                        )))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/production/" + cancelRunId + "/start")
                        .header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("IN_PROGRESS"));

        // IN_PROGRESS run blocked on legacy record-output on both /api/production and /api/production-runs
        mockMvc.perform(post("/api/production-runs/" + cancelRunId + "/record-output")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"goodOutputQty\":100}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/production/" + cancelRunId + "/record-output")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"goodOutputQty\":100}"))
                .andExpect(status().isBadRequest());

        // FIX 5: Before actuals recorded -> variance MUST be NOT_APPLICABLE and stored flags false
        mockMvc.perform(get("/api/production/" + cancelRunId + "/variance")
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.consumptionAlert").value(false))
                .andExpect(jsonPath("$.data.materials[0].varianceStatus").value("NOT_APPLICABLE"));

        // Cancel BEFORE actuals/output -> full reversal in normalized base units & base unit costs!
        // Flour: issued 1000 g (1 kg @ ₹42) -> reversed +1 kg (+₹42) => 10 kg, ₹420.00!
        // Oil: issued 500 ml (0.5 L @ ₹140) -> reversed +0.5 L (+₹70) => 5 L, ₹700.00!
        mockMvc.perform(post("/api/production/" + cancelRunId + "/cancel")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Cancelled before actuals\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"));

        // Duplicate cancellation rejected
        mockMvc.perform(post("/api/production/" + cancelRunId + "/cancel")
                        .header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isBadRequest());

        StockBalance balFlourAfterCancel = stockBalanceRepository.findById(flourKgId).orElseThrow();
        StockBalance balOilAfterCancel = stockBalanceRepository.findById(oilLitreId).orElseThrow();
        assertEquals(0, new BigDecimal("10.0000").compareTo(balFlourAfterCancel.getQuantityOnHand()));
        assertEquals(0, new BigDecimal("420.00").compareTo(balFlourAfterCancel.getTotalValue()));
        assertEquals(0, new BigDecimal("5.0000").compareTo(balOilAfterCancel.getQuantityOnHand()));
        assertEquals(0, new BigDecimal("700.00").compareTo(balOilAfterCancel.getTotalValue()));

        // -----------------------------------------------------------------
        // FIX 1, FIX 2 PART B, FIX 3, FIX 5: Run 2 -> actuals completeness, zero-consumption, g/ml return cost, safe cancel guard
        // -----------------------------------------------------------------
        long run2Id = createPlannedRun(supervisorToken, prodId, packId, bomId, 100);
        mockMvc.perform(post("/api/production/" + run2Id + "/start")
                        .header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isOk());

        // FIX 1: Missing one BOM component -> 400 and actualsRecorded MUST stay false
        mockMvc.perform(put("/api/production/" + run2Id + "/materials/actual")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("items", List.of(
                                Map.of("inventoryItemId", flourKgId, "actualConsumedQty", 1000, "returnedQty", 0, "unitCode", "g"),
                                Map.of("inventoryItemId", oilLitreId, "actualConsumedQty", 500, "returnedQty", 0, "unitCode", "ml")
                        )))))
                .andExpect(status().isBadRequest());
        assertFalse(productionRunRepository.findById(run2Id).orElseThrow().isActualsRecorded());

        // FIX 1: Duplicate component -> 400 and actualsRecorded stays false
        mockMvc.perform(put("/api/production/" + run2Id + "/materials/actual")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("items", List.of(
                                Map.of("inventoryItemId", flourKgId, "actualConsumedQty", 1000, "returnedQty", 0, "unitCode", "g"),
                                Map.of("inventoryItemId", flourKgId, "actualConsumedQty", 0, "returnedQty", 1000, "unitCode", "g"),
                                Map.of("inventoryItemId", oilLitreId, "actualConsumedQty", 500, "returnedQty", 0, "unitCode", "ml")
                        )))))
                .andExpect(status().isBadRequest());
        assertFalse(productionRunRepository.findById(run2Id).orElseThrow().isActualsRecorded());

        // FIX 1: Unknown component -> 400 and actualsRecorded stays false
        mockMvc.perform(put("/api/production/" + run2Id + "/materials/actual")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("items", List.of(
                                Map.of("inventoryItemId", flourKgId, "actualConsumedQty", 1000, "returnedQty", 0, "unitCode", "g"),
                                Map.of("inventoryItemId", oilLitreId, "actualConsumedQty", 500, "returnedQty", 0, "unitCode", "ml"),
                                Map.of("inventoryItemId", 999999L, "actualConsumedQty", 100, "returnedQty", 0, "unitCode", "piece")
                        )))))
                .andExpect(status().isBadRequest());
        assertFalse(productionRunRepository.findById(run2Id).orElseThrow().isActualsRecorded());

        // FIX 1 & FIX 3 & FIX 5: Complete entries with:
        // - Flour: consumed 500 g, returned 500 g (@ ₹42/kg => return value MUST be ₹21.00, NOT ₹21,000!)
        // - Oil: ZERO actual consumption (0 ml consumed, 500 ml returned @ ₹140/L => return value ₹70.00!) -> MUST stay 0 and variance = -100%!
        // - Pouches: consumed 80 piece, returned 20 piece (@ ₹2.50/pc => return value ₹50.00!)
        mockMvc.perform(put("/api/production/" + run2Id + "/materials/actual")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("items", List.of(
                                Map.of("inventoryItemId", flourKgId, "actualConsumedQty", 500, "wastageQty", 0, "returnedQty", 500, "unitCode", "g"),
                                Map.of("inventoryItemId", oilLitreId, "actualConsumedQty", 0, "wastageQty", 0, "returnedQty", 500, "unitCode", "ml"),
                                Map.of("inventoryItemId", pouchPcId, "actualConsumedQty", 80, "wastageQty", 0, "returnedQty", 20, "unitCode", "piece")
                        )))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.actualsRecorded").value(true));

        // FIX 5: Zero actual consumption stays 0; stored variance & variance API match 100%
        JsonNode run2Var = objectMapper.readTree(mockMvc.perform(get("/api/production/" + run2Id + "/variance")
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.consumptionAlert").value(true))
                .andReturn().getResponse().getContentAsString()).path("data");

        ProductionRun run2Entity = productionRunRepository.findDetailedById(run2Id).orElseThrow();
        assertTrue(run2Entity.isConsumptionAlert());
        Map<Long, JsonNode> apiMatMap = new HashMap<>();
        for (JsonNode n : run2Var.path("materials")) {
            apiMatMap.put(n.path("inventoryItemId").asLong(), n);
        }
        for (var mi : run2Entity.getMaterialIssues()) {
            JsonNode apiLine = apiMatMap.get(mi.getInventoryItem().getId());
            assertEquals(0, mi.getVarianceQty().compareTo(new BigDecimal(apiLine.path("varianceQty").asText())));
            assertEquals(0, mi.getVariancePct().compareTo(new BigDecimal(apiLine.path("variancePct").asText())));
            assertEquals(mi.isVarianceFlagged(), "ABOVE_TOLERANCE".equals(apiLine.path("varianceStatus").asText()));
        }
        // Explicitly assert Oil zero consumption: actual=0, varPct=-100.00, ABOVE_TOLERANCE
        assertEquals(0, BigDecimal.ZERO.compareTo(new BigDecimal(apiMatMap.get(oilLitreId).path("actualConsumedQty").asText())));
        assertEquals(0, new BigDecimal("-100.00").compareTo(new BigDecimal(apiMatMap.get(oilLitreId).path("variancePct").asText())));
        assertEquals("ABOVE_TOLERANCE", apiMatMap.get(oilLitreId).path("varianceStatus").asText());

        // FIX 2: Cancel AFTER actuals recorded MUST be rejected
        mockMvc.perform(post("/api/production/" + run2Id + "/cancel")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Should fail after actuals\"}"))
                .andExpect(status().isBadRequest());

        // Record output & complete Run 2 cleanly
        mockMvc.perform(put("/api/production/" + run2Id + "/output")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"goodOutputQty\":80,\"rejectedOutputQty\":0}"))
                .andExpect(status().isOk());

        // FIX 2: Cancel AFTER output recorded (even before completion) MUST also be rejected
        mockMvc.perform(post("/api/production/" + run2Id + "/cancel")
                        .header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/production/" + run2Id + "/complete")
                        .header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));

        // FIX 4: Completed Phase 7 run cannot be posted again via legacy route (no duplicate FG receipt)
        mockMvc.perform(post("/api/production-runs/" + run2Id + "/record-output")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"goodOutputQty\":80}"))
                .andExpect(status().isBadRequest());

        // FIX 3 EXACT VALUATION CHECKS:
        // Flour: started 10 kg (₹420), consumed 500 g (0.5 kg = ₹21), returned 500 g (0.5 kg = ₹21) => 9.5000 kg, ₹399.00!
        StockBalance balFlour = stockBalanceRepository.findById(flourKgId).orElseThrow();
        assertEquals(0, new BigDecimal("9.5000").compareTo(balFlour.getQuantityOnHand()));
        assertEquals(0, new BigDecimal("399.00").compareTo(balFlour.getTotalValue()));

        // Oil: started 5 L (₹700), issued 0.5 L, zero consumed & returned 500 ml (0.5 L = ₹70) => 5.0000 L, ₹700.00!
        StockBalance balOil = stockBalanceRepository.findById(oilLitreId).orElseThrow();
        assertEquals(0, new BigDecimal("5.0000").compareTo(balOil.getQuantityOnHand()));
        assertEquals(0, new BigDecimal("700.00").compareTo(balOil.getTotalValue()));

        // Pouches (base unit): started 200 pc (₹500), consumed 80 pc, returned 20 pc => 120.0000 pc, ₹300.00!
        StockBalance balPouch = stockBalanceRepository.findById(pouchPcId).orElseThrow();
        assertEquals(0, new BigDecimal("120.0000").compareTo(balPouch.getQuantityOnHand()));
        assertEquals(0, new BigDecimal("300.00").compareTo(balPouch.getTotalValue()));

        // Zero reconciliation discrepancies across all three items
        for (long checkId : List.of(flourKgId, oilLitreId, pouchPcId)) {
            var rec = inventoryService.reconcileStock().stream()
                    .filter(r -> r.inventoryItemId().equals(checkId))
                    .findFirst().orElseThrow();
            assertTrue(rec.reconciled(), "Stock balance vs ledger discrepancy for item " + checkId);
        }

        // FIX 2 PART C: Dedicated test for cancel rejected after output WITHOUT calling actuals first
        long run3Id = createPlannedRun(supervisorToken, prodId, packId, bomId, 100);
        mockMvc.perform(post("/api/production/" + run3Id + "/start")
                        .header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/production/" + run3Id + "/output")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"goodOutputQty\":50,\"rejectedOutputQty\":0}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/production/" + run3Id + "/cancel")
                        .header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isBadRequest());
    }

    @Test
    void preservesExactInventoryAndFinishedGoodsValuationOnUnevenMaterialReturnsAndCancellations() throws Exception {
        String adminToken = login("admin");
        String supervisorToken = login("supervisor");
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();

        JsonNode prod = createProduct(adminToken, "VAL-RET-" + suffix, "Valuation Murukku " + suffix);
        long prodId = prod.path("id").asLong();
        long packId = prod.path("packSizes").get(0).path("id").asLong();
        JsonNode fgSummary = objectMapper.readTree(mockMvc.perform(get("/api/inventory/summary")
                        .param("itemType", "FINISHED_GOOD")
                        .param("search", "Valuation Murukku " + suffix)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).path("data");
        long fgItemId = fgSummary.get(0).path("inventoryItemId").asLong();

        // Raw item: 3 kg with total carrying value ₹1.01 (0.3367/kg); Packaging item: 300 pieces with total ₹1.00 (0.0033/piece)
        long rawKgId = inventoryService.createInventoryItem(new com.factory.orderaudit.inventory.InventoryDtos.CreateInventoryItemRequest(
                "RM-VAL-" + suffix, "Uneven Raw " + suffix, InventoryItemType.RAW_MATERIAL, "kg", BigDecimal.ZERO)).getId();
        long pkgPcId = inventoryService.createInventoryItem(new com.factory.orderaudit.inventory.InventoryDtos.CreateInventoryItemRequest(
                "PK-VAL-" + suffix, "Uneven Pouch " + suffix, InventoryItemType.PACKAGING_MATERIAL, "piece", BigDecimal.ZERO)).getId();

        User adminUser = userRepository.findByUsername("admin").orElseThrow();
        inventoryService.recordReceiptWithTotalCost(
                rawKgId, new BigDecimal("3"), "kg", new BigDecimal("1.01"),
                StockTransactionType.OPENING, "TEST", rawKgId, "OP-R-" + suffix, LocalDate.now(), adminUser, "uneven raw");
        inventoryService.recordReceiptWithTotalCost(
                pkgPcId, new BigDecimal("300"), "piece", new BigDecimal("1.00"),
                StockTransactionType.OPENING, "TEST", pkgPcId, "OP-P-" + suffix, LocalDate.now(), adminUser, "uneven pkg");

        // Active BOM consuming all 3 kg and all 300 pieces per batch of 100 packets
        String bomResp = mockMvc.perform(post("/api/boms")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "bomCode", "BOM-VALR-" + suffix,
                                "productId", prodId,
                                "packSizeId", packId,
                                "expectedOutputQty", 100,
                                "activateImmediately", true,
                                "items", List.of(
                                        Map.of("inventoryItemId", rawKgId, "standardQty", 3, "unitCode", "kg"),
                                        Map.of("inventoryItemId", pkgPcId, "standardQty", 300, "unitCode", "piece", "packagingRule", "UNIT_PACK")
                                )
                        ))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long bomId = objectMapper.readTree(bomResp).path("data").path("id").asLong();

        // Part A: Start & cancel run issuing full 3 kg (₹1.01) & 300 pouches (₹1.00) -> exact ₹1.01 & ₹1.00 restored
        long cancelRunId = createPlannedRun(supervisorToken, prodId, packId, bomId, 100);
        mockMvc.perform(post("/api/production/" + cancelRunId + "/start")
                        .header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isOk());
        assertEquals(0, new BigDecimal("0.00").compareTo(stockBalanceRepository.findById(rawKgId).orElseThrow().getTotalValue()));
        assertEquals(0, new BigDecimal("0.00").compareTo(stockBalanceRepository.findById(pkgPcId).orElseThrow().getTotalValue()));

        mockMvc.perform(post("/api/production/" + cancelRunId + "/cancel")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Verify exact full-value reversal\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"));
        assertEquals(0, new BigDecimal("1.01").compareTo(stockBalanceRepository.findById(rawKgId).orElseThrow().getTotalValue()));
        assertEquals(0, new BigDecimal("1.00").compareTo(stockBalanceRepository.findById(pkgPcId).orElseThrow().getTotalValue()));

        // Part B: Start run issuing 3 kg (₹1.01) & 300 pouches (₹1.00), then return half raw (1.5 kg) & 200 pouches
        long runId = createPlannedRun(supervisorToken, prodId, packId, bomId, 100);
        mockMvc.perform(post("/api/production/" + runId + "/start")
                        .header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isOk());

        mockMvc.perform(put("/api/production/" + runId + "/materials/actual")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("items", List.of(
                                Map.of("inventoryItemId", rawKgId, "actualConsumedQty", 1.5, "wastageQty", 0, "returnedQty", 1.5, "unitCode", "kg"),
                                Map.of("inventoryItemId", pkgPcId, "actualConsumedQty", 100, "wastageQty", 0, "returnedQty", 200, "unitCode", "piece")
                        )))))
                .andExpect(status().isOk());

        mockMvc.perform(put("/api/production/" + runId + "/output")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"goodOutputQty\":10,\"rejectedOutputQty\":0}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/production/" + runId + "/complete")
                        .header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isOk());

        // Exact conservation of total carrying value: raw remaining + pkg remaining + FG valuation == 1.01 + 1.00 = 2.01
        StockBalance rawEnd = stockBalanceRepository.findById(rawKgId).orElseThrow();
        StockBalance pkgEnd = stockBalanceRepository.findById(pkgPcId).orElseThrow();
        StockBalance fgEnd = stockBalanceRepository.findById(fgItemId).orElseThrow();

        // 1.5/3 * 1.01 = 0.505 -> return 0.51, net consumed 0.50; 200/300 * 1.00 = 0.67, net consumed 0.33 => FG = 0.83
        assertEquals(0, new BigDecimal("0.51").compareTo(rawEnd.getTotalValue()));
        assertEquals(0, new BigDecimal("0.67").compareTo(pkgEnd.getTotalValue()));
        assertEquals(0, new BigDecimal("0.83").compareTo(fgEnd.getTotalValue()));
        assertEquals(0, new BigDecimal("2.01").compareTo(
                rawEnd.getTotalValue().add(pkgEnd.getTotalValue()).add(fgEnd.getTotalValue())));

        for (Long checkId : List.of(rawKgId, pkgPcId, fgItemId)) {
            var rec = inventoryService.reconcileStock().stream()
                    .filter(r -> r.inventoryItemId().equals(checkId))
                    .findFirst().orElseThrow();
            assertTrue(rec.reconciled(), "Reconciliation mismatch after return/completion for item " + checkId);
        }
    }

    private long createPlannedRun(String token, long prodId, long packId, long bomId, double qty) throws Exception {
        String resp = mockMvc.perform(post("/api/production")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "productId", prodId,
                                "packSizeId", packId,
                                "bomId", bomId,
                                "plannedOutputQty", qty
                        ))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(resp).path("data").path("id").asLong();
    }
}
