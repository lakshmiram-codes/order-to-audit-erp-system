package com.factory.orderaudit;

import com.factory.orderaudit.audit.AuditLog;
import com.factory.orderaudit.audit.AuditLogRepository;
import com.factory.orderaudit.bom.BillOfMaterials;
import com.factory.orderaudit.bom.BomRepository;
import com.factory.orderaudit.bom.BomService;
import com.factory.orderaudit.bom.BomStatus;
import com.factory.orderaudit.inventory.*;
import com.factory.orderaudit.product.Product;
import com.factory.orderaudit.product.ProductRepository;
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
import org.springframework.transaction.support.TransactionTemplate;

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

class BomManagementIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private InventoryItemRepository inventoryItemRepository;

    @Autowired
    private StockLedgerRepository stockLedgerRepository;

    @Autowired
    private BomRepository bomRepository;

    @Autowired
    private BomService bomService;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private String login(String username) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of("username", username, "password", "Password@123"));
        String resp = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(resp).path("data").path("token").asText();
    }

    private JsonNode createProduct(String adminToken, String sku, String name, String productType) throws Exception {
        String payload = objectMapper.writeValueAsString(Map.ofEntries(
                Map.entry("sku", sku),
                Map.entry("name", name),
                Map.entry("category", "Snacks"),
                Map.entry("productType", productType),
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

    private long createMaterial(String adminToken, String code, String name, String type, String unit) throws Exception {
        String resp = mockMvc.perform(post("/api/inventory/items")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", code,
                                "name", name,
                                "itemType", type,
                                "unitCode", unit,
                                "reorderLevel", 5
                        ))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(resp).path("data").path("id").asLong();
    }

    @Test
    void benchmarkMurukku200gBomAnd400PacketCalculationPreserveLedgerAndStock() throws Exception {
        String auditorToken = login("auditor");
        Product murukku = productRepository.findBySku("MRK-200G").orElseThrow();
        BillOfMaterials seededBom = bomRepository.findFirstByProductIdAndActiveTrueOrderByVersionNumberDesc(murukku.getId())
                .orElseThrow();

        long ledgerCountBefore = stockLedgerRepository.count();

        // Verify benchmark BOM header and 5 inputs
        mockMvc.perform(get("/api/boms/" + seededBom.getId())
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.bomCode").value("BOM-MRK-200G"))
                .andExpect(jsonPath("$.data.packLabel").value("200 g"))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.expectedOutputQty").value(200))
                .andExpect(jsonPath("$.data.items.length()").value(5));

        // Calculate BOM for 400 packets -> exact benchmark scaled values, read-only estimate
        String calcJson = mockMvc.perform(post("/api/boms/" + seededBom.getId() + "/calculate")
                        .header("Authorization", "Bearer " + auditorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedOutputQty\": 400}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.readOnlyEstimate").value(true))
                .andExpect(jsonPath("$.data.scaleFactor").value(2))
                .andReturn().getResponse().getContentAsString();

        JsonNode components = objectMapper.readTree(calcJson).path("data").path("components");
        Map<String, BigDecimal> scaledByCode = new HashMap<>();
        Map<String, String> unitByCode = new HashMap<>();
        for (JsonNode c : components) {
            scaledByCode.put(c.path("itemCode").asText(), new BigDecimal(c.path("scaledQty").asText()));
            unitByCode.put(c.path("itemCode").asText(), c.path("unitCode").asText());
        }

        assertEquals(0, new BigDecimal("80").compareTo(scaledByCode.get("RM-FLOUR")));
        assertEquals("kg", unitByCode.get("RM-FLOUR"));
        assertEquals(0, new BigDecimal("20").compareTo(scaledByCode.get("RM-OIL")));
        assertEquals("litre", unitByCode.get("RM-OIL"));
        assertEquals(0, new BigDecimal("2.4").compareTo(scaledByCode.get("RM-SPICE")));
        assertEquals("kg", unitByCode.get("RM-SPICE"));
        assertEquals(0, new BigDecimal("400").compareTo(scaledByCode.get("PKG-POUCH-200G")));
        assertEquals("piece", unitByCode.get("PKG-POUCH-200G"));
        assertEquals(0, new BigDecimal("20").compareTo(scaledByCode.get("PKG-CARTON")));
        assertEquals("piece", unitByCode.get("PKG-CARTON"));

        // Calculation MUST NOT touch stock_ledger
        assertEquals(ledgerCountBefore, stockLedgerRepository.count());
    }

    @Test
    void enforcesAllBomBusinessValidationsAndPackSizeIntegrity() throws Exception {
        String adminToken = login("admin");
        String supervisorToken = login("supervisor");
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();

        JsonNode fgProd = createProduct(adminToken, "FG-BOM-" + suffix, "Mixture " + suffix, "FINISHED_GOOD");
        long fgId = fgProd.path("id").asLong();
        long fgPackId = fgProd.path("packSizes").get(0).path("id").asLong();

        JsonNode otherProd = createProduct(adminToken, "FG-OTH-" + suffix, "Other Snack " + suffix, "FINISHED_GOOD");
        long otherPackId = otherProd.path("packSizes").get(0).path("id").asLong();

        JsonNode rawAsProd = createProduct(adminToken, "RM-PRD-" + suffix, "Non-FG Raw Product " + suffix, "RAW_MATERIAL");
        long rawProdId = rawAsProd.path("id").asLong();

        JsonNode inactiveProd = createProduct(adminToken, "FG-INA-" + suffix, "Inactive Snack " + suffix, "FINISHED_GOOD");
        long inactiveProdId = inactiveProd.path("id").asLong();
        mockMvc.perform(patch("/api/products/" + inactiveProdId + "/status?active=false")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        long flourId = createMaterial(adminToken, "RM-V-" + suffix, "Gram Flour " + suffix, "RAW_MATERIAL", "kg");
        long pouchId = createMaterial(adminToken, "PKG-V-" + suffix, "Pouch " + suffix, "PACKAGING_MATERIAL", "piece");
        long inactiveMatId = createMaterial(adminToken, "RM-VI-" + suffix, "Inactive Spice " + suffix, "RAW_MATERIAL", "kg");
        InventoryItem inactiveMat = inventoryItemRepository.findById(inactiveMatId).orElseThrow();
        inactiveMat.setActive(false);
        inventoryItemRepository.save(inactiveMat);

        InventoryItem fgStockItem = inventoryItemRepository.findByCode("FG-MRK-200G").orElseThrow();

        // 1. Reject inactive finished product
        mockMvc.perform(post("/api/boms")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "productId", inactiveProdId,
                                "expectedOutputQty", 100,
                                "items", List.of(Map.of("inventoryItemId", flourId, "standardQty", 10, "unitCode", "kg"))
                        ))))
                .andExpect(status().isBadRequest());

        // 2. Reject non-FINISHED_GOOD product as BOM output
        mockMvc.perform(post("/api/boms")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "productId", rawProdId,
                                "expectedOutputQty", 100,
                                "items", List.of(Map.of("inventoryItemId", flourId, "standardQty", 10, "unitCode", "kg"))
                        ))))
                .andExpect(status().isBadRequest());

        // 3. Reject non-existent component
        mockMvc.perform(post("/api/boms")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "productId", fgId,
                                "expectedOutputQty", 100,
                                "items", List.of(Map.of("inventoryItemId", 9999999L, "standardQty", 10, "unitCode", "kg"))
                        ))))
                .andExpect(status().isNotFound());

        // 4. Reject inactive component
        mockMvc.perform(post("/api/boms")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "productId", fgId,
                                "expectedOutputQty", 100,
                                "items", List.of(Map.of("inventoryItemId", inactiveMatId, "standardQty", 10, "unitCode", "kg"))
                        ))))
                .andExpect(status().isBadRequest());

        // 5. Reject FINISHED_GOOD component
        mockMvc.perform(post("/api/boms")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "productId", fgId,
                                "expectedOutputQty", 100,
                                "items", List.of(Map.of("inventoryItemId", fgStockItem.getId(), "standardQty", 10, "unitCode", "packet"))
                        ))))
                .andExpect(status().isBadRequest());

        // 6. Reject duplicate components in same BOM version
        mockMvc.perform(post("/api/boms")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "productId", fgId,
                                "expectedOutputQty", 100,
                                "items", List.of(
                                        Map.of("inventoryItemId", flourId, "standardQty", 10, "unitCode", "kg"),
                                        Map.of("inventoryItemId", flourId, "standardQty", 5, "unitCode", "kg")
                                )
                        ))))
                .andExpect(status().isBadRequest());

        // 7. Reject zero and negative quantities
        mockMvc.perform(post("/api/boms")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "productId", fgId,
                                "expectedOutputQty", 100,
                                "items", List.of(Map.of("inventoryItemId", flourId, "standardQty", 0, "unitCode", "kg"))
                        ))))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/boms")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "productId", fgId,
                                "expectedOutputQty", -10,
                                "items", List.of(Map.of("inventoryItemId", flourId, "standardQty", 5, "unitCode", "kg"))
                        ))))
                .andExpect(status().isBadRequest());

        // 8. Reject incompatible unit (litre on kg item; packet on piece item)
        mockMvc.perform(post("/api/boms")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "productId", fgId,
                                "expectedOutputQty", 100,
                                "items", List.of(Map.of("inventoryItemId", flourId, "standardQty", 5, "unitCode", "litre"))
                        ))))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/boms")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "productId", fgId,
                                "expectedOutputQty", 100,
                                "items", List.of(Map.of("inventoryItemId", pouchId, "standardQty", 100, "unitCode", "packet"))
                        ))))
                .andExpect(status().isBadRequest());

        // 9. Reject pack size belonging to another product
        mockMvc.perform(post("/api/boms")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "productId", fgId,
                                "packSizeId", otherPackId,
                                "expectedOutputQty", 100,
                                "items", List.of(Map.of("inventoryItemId", flourId, "standardQty", 10, "unitCode", "kg"))
                        ))))
                .andExpect(status().isBadRequest());

        // 10. Reject incomplete BOM activation (0 components -> draft succeeds, activate rejected)
        String incompleteResp = mockMvc.perform(post("/api/boms")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "productId", fgId,
                                "packSizeId", fgPackId,
                                "expectedOutputQty", 100,
                                "items", List.of()
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andReturn().getResponse().getContentAsString();
        long incompleteId = objectMapper.readTree(incompleteResp).path("data").path("id").asLong();

        mockMvc.perform(post("/api/boms/" + incompleteId + "/activate")
                        .header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isBadRequest());
    }

    @Test
    void versionLifecyclePreservesHistoryPreventsActiveEditsSupportsComparisonAndAudits() throws Exception {
        String adminToken = login("admin");
        String supervisorToken = login("supervisor");
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();

        JsonNode fgProd = createProduct(adminToken, "FG-VER-" + suffix, "Thattai " + suffix, "FINISHED_GOOD");
        long fgId = fgProd.path("id").asLong();
        long fgPackId = fgProd.path("packSizes").get(0).path("id").asLong();
        long flourId = createMaterial(adminToken, "RM-VR1-" + suffix, "Rice Flour " + suffix, "RAW_MATERIAL", "kg");
        long oilId = createMaterial(adminToken, "RM-VR2-" + suffix, "Groundnut Oil " + suffix, "RAW_MATERIAL", "litre");

        // Create DRAFT v1 (with unit conversion: 20000 g -> 20 kg baseQty)
        String v1CreateResp = mockMvc.perform(post("/api/boms")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "bomCode", "BOM-VER-" + suffix,
                                "productId", fgId,
                                "packSizeId", fgPackId,
                                "expectedOutputQty", 100,
                                "outputUnitCode", "packet",
                                "effectiveDate", LocalDate.now().toString(),
                                "description", "Initial v1 draft",
                                "items", List.of(
                                        Map.of("inventoryItemId", flourId, "standardQty", 20000, "unitCode", "g")
                                )
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.versionNumber").value(1))
                .andExpect(jsonPath("$.data.items[0].baseQty").value(20))
                .andReturn().getResponse().getContentAsString();
        long v1Id = objectMapper.readTree(v1CreateResp).path("data").path("id").asLong();

        // Update DRAFT v1
        mockMvc.perform(put("/api/boms/" + v1Id)
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "productId", fgId,
                                "packSizeId", fgPackId,
                                "expectedOutputQty", 100,
                                "outputUnitCode", "packet",
                                "description", "Updated v1 draft",
                                "items", List.of(
                                        Map.of("inventoryItemId", flourId, "standardQty", 22, "unitCode", "kg")
                                )
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].standardQty").value(22));

        // Activate v1 -> ACTIVE
        mockMvc.perform(post("/api/boms/" + v1Id + "/activate")
                        .header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        // Editing an ACTIVE BOM must fail
        mockMvc.perform(put("/api/boms/" + v1Id)
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "productId", fgId,
                                "packSizeId", fgPackId,
                                "expectedOutputQty", 100,
                                "items", List.of(Map.of("inventoryItemId", flourId, "standardQty", 99, "unitCode", "kg"))
                        ))))
                .andExpect(status().isBadRequest());

        // Create v2 from ACTIVE v1 -> v2 is DRAFT with copied components, v1 remains ACTIVE
        String v2Resp = mockMvc.perform(post("/api/boms/" + v1Id + "/create-version")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"Version 2 oil addition\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.versionNumber").value(2))
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andReturn().getResponse().getContentAsString();
        long v2Id = objectMapper.readTree(v2Resp).path("data").path("id").asLong();

        // Edit DRAFT v2: increase flour to 25 kg + add 8 litre oil
        mockMvc.perform(put("/api/boms/" + v2Id)
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "productId", fgId,
                                "packSizeId", fgPackId,
                                "expectedOutputQty", 100,
                                "outputUnitCode", "packet",
                                "items", List.of(
                                        Map.of("inventoryItemId", flourId, "standardQty", 25, "unitCode", "kg"),
                                        Map.of("inventoryItemId", oilId, "standardQty", 8, "unitCode", "litre")
                                )
                        ))))
                .andExpect(status().isOk());

        // Activate v2 -> v1 automatically becomes SUPERSEDED, only v2 is ACTIVE
        mockMvc.perform(post("/api/boms/" + v2Id + "/activate")
                        .header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));

        mockMvc.perform(get("/api/boms/" + v1Id)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUPERSEDED"))
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].standardQty").value(22));

        // Product & Version History & Version Compare endpoints
        mockMvc.perform(get("/api/boms/product/" + fgId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));

        mockMvc.perform(get("/api/boms/" + v2Id + "/versions")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));

        mockMvc.perform(get("/api/boms/" + v1Id + "/compare/" + v2Id)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.diffs[*].changeType", hasItem("MODIFIED")))
                .andExpect(jsonPath("$.data.diffs[*].changeType", hasItem("ADDED")));

        // Deactivate v2 -> INACTIVE
        mockMvc.perform(post("/api/boms/" + v2Id + "/deactivate")
                        .header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("INACTIVE"));

        // Verify all 5 audit events emitted
        List<String> actions = auditLogRepository.findByEntityTypeOrderByCreatedAtDescIdDesc("BOM", PageRequest.of(0, 50))
                .getContent().stream().map(AuditLog::getAction).toList();
        assertTrue(actions.containsAll(List.of(
                "BOM_CREATED", "BOM_DRAFT_UPDATED", "BOM_VERSION_CREATED", "BOM_ACTIVATED", "BOM_DEACTIVATED"
        )));
    }

    @Test
    void concurrentActivationsNeverLeaveTwoActiveBomsForSameProductAndPackSize() throws Exception {
        String adminToken = login("admin");
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        JsonNode fgProd = createProduct(adminToken, "FG-CONC-" + suffix, "Conc Ribbon " + suffix, "FINISHED_GOOD");
        long fgId = fgProd.path("id").asLong();
        long fgPackId = fgProd.path("packSizes").get(0).path("id").asLong();
        long flourId = createMaterial(adminToken, "RM-CN-" + suffix, "Besan " + suffix, "RAW_MATERIAL", "kg");

        String draftBody = objectMapper.writeValueAsString(Map.of(
                "productId", fgId,
                "packSizeId", fgPackId,
                "expectedOutputQty", 100,
                "items", List.of(Map.of("inventoryItemId", flourId, "standardQty", 20, "unitCode", "kg"))
        ));

        long d1 = objectMapper.readTree(mockMvc.perform(post("/api/boms")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(draftBody))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .path("data").path("id").asLong();

        long d2 = objectMapper.readTree(mockMvc.perform(post("/api/boms")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(draftBody))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .path("data").path("id").asLong();

        // 1. Two threads concurrently activating TWO DIFFERENT drafts (d1 and d2) -> strictly 1 ACTIVE at end
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        for (long targetId : List.of(d1, d2)) {
            futures.add(pool.submit(() -> {
                SecurityContext ctx = SecurityContextHolder.createEmptyContext();
                ctx.setAuthentication(new UsernamePasswordAuthenticationToken(
                        "admin", null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
                SecurityContextHolder.setContext(ctx);
                ready.countDown();
                try {
                    start.await(5, TimeUnit.SECONDS);
                    bomService.activate(targetId);
                } catch (Exception e) {
                    throw new RuntimeException(e);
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

        List<BillOfMaterials> activeOnes = transactionTemplate.execute(s ->
                bomRepository.findActiveByProductAndPack(fgId, fgPackId));
        assertNotNull(activeOnes);
        assertEquals(1, activeOnes.size(), "At most one BOM version can be ACTIVE for the same product & pack size");

        // 2. Two threads concurrently activating the SAME new draft d3 -> strictly 1 succeeds, 1 fails
        long d3 = objectMapper.readTree(mockMvc.perform(post("/api/boms")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(draftBody))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .path("data").path("id").asLong();

        CountDownLatch ready2 = new CountDownLatch(2);
        CountDownLatch start2 = new CountDownLatch(1);
        AtomicInteger ok = new AtomicInteger();
        AtomicInteger fail = new AtomicInteger();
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
                    bomService.activate(d3);
                    ok.incrementAndGet();
                } catch (Exception ex) {
                    fail.incrementAndGet();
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

        assertEquals(1, ok.get());
        assertEquals(1, fail.get());
        assertEquals(1, bomRepository.findActiveByProductAndPack(fgId, fgPackId).size());
    }

    @Test
    void enforcesAllFiveRolesAndAuditorReadOnlyOnBomEndpoints() throws Exception {
        String adminToken = login("admin");
        String supervisorToken = login("supervisor");
        String ownerToken = login("owner");
        String auditorToken = login("auditor");
        String salesmanToken = login("salesman_a");

        Product murukku = productRepository.findBySku("MRK-200G").orElseThrow();
        long seededBomId = bomRepository.findFirstByProductIdAndActiveTrueOrderByVersionNumberDesc(murukku.getId())
                .orElseThrow().getId();
        InventoryItem flour = inventoryItemRepository.findByCode("RM-FLOUR").orElseThrow();

        String bomPayload = objectMapper.writeValueAsString(Map.of(
                "productId", murukku.getId(),
                "expectedOutputQty", 200,
                "items", List.of(Map.of("inventoryItemId", flour.getId(), "standardQty", 40, "unitCode", "kg"))
        ));

        // Unauthenticated -> 401
        mockMvc.perform(get("/api/boms")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/boms").contentType(MediaType.APPLICATION_JSON).content(bomPayload))
                .andExpect(status().isUnauthorized());

        // Read & Read-only Calculate: ADMIN, PRODUCTION_SUPERVISOR, OWNER, ACCOUNTANT_AUDITOR -> 200; SALESMAN -> 403
        for (String tok : List.of(adminToken, supervisorToken, ownerToken, auditorToken)) {
            mockMvc.perform(get("/api/boms").header("Authorization", "Bearer " + tok)).andExpect(status().isOk());
            mockMvc.perform(get("/api/boms/" + seededBomId).header("Authorization", "Bearer " + tok)).andExpect(status().isOk());
            mockMvc.perform(get("/api/boms/product/" + murukku.getId()).header("Authorization", "Bearer " + tok)).andExpect(status().isOk());
            mockMvc.perform(get("/api/boms/" + seededBomId + "/versions").header("Authorization", "Bearer " + tok)).andExpect(status().isOk());
            mockMvc.perform(post("/api/boms/" + seededBomId + "/calculate")
                            .header("Authorization", "Bearer " + tok)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"requestedOutputQty\":400}"))
                    .andExpect(status().isOk());
        }

        // SALESMAN denied everywhere on /api/boms
        mockMvc.perform(get("/api/boms").header("Authorization", "Bearer " + salesmanToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/boms/" + seededBomId).header("Authorization", "Bearer " + salesmanToken)).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/boms/" + seededBomId + "/calculate")
                        .header("Authorization", "Bearer " + salesmanToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedOutputQty\":400}"))
                .andExpect(status().isForbidden());

        // Mutations strictly forbidden for OWNER, ACCOUNTANT_AUDITOR, and SALESMAN
        for (String tok : List.of(ownerToken, auditorToken, salesmanToken)) {
            mockMvc.perform(post("/api/boms").header("Authorization", "Bearer " + tok)
                    .contentType(MediaType.APPLICATION_JSON).content(bomPayload)).andExpect(status().isForbidden());
            mockMvc.perform(put("/api/boms/" + seededBomId).header("Authorization", "Bearer " + tok)
                    .contentType(MediaType.APPLICATION_JSON).content(bomPayload)).andExpect(status().isForbidden());
            mockMvc.perform(post("/api/boms/" + seededBomId + "/create-version").header("Authorization", "Bearer " + tok))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/boms/" + seededBomId + "/activate").header("Authorization", "Bearer " + tok))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/boms/" + seededBomId + "/deactivate").header("Authorization", "Bearer " + tok))
                    .andExpect(status().isForbidden());
            mockMvc.perform(patch("/api/boms/" + seededBomId + "/active?active=false").header("Authorization", "Bearer " + tok))
                    .andExpect(status().isForbidden());
        }
    }
}
