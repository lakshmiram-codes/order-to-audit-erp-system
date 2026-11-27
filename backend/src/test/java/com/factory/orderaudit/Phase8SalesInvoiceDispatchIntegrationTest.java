package com.factory.orderaudit;

import com.factory.orderaudit.audit.AuditLog;
import com.factory.orderaudit.audit.AuditLogRepository;
import com.factory.orderaudit.customer.Customer;
import com.factory.orderaudit.customer.CustomerRepository;
import com.factory.orderaudit.inventory.InventoryService;
import com.factory.orderaudit.inventory.StockBalanceRepository;
import com.factory.orderaudit.inventory.StockLedgerRepository;
import com.factory.orderaudit.inventory.StockTransactionType;
import com.factory.orderaudit.invoice.DispatchRepository;
import com.factory.orderaudit.invoice.InvoiceRepository;
import com.factory.orderaudit.product.Product;
import com.factory.orderaudit.product.ProductPackSize;
import com.factory.orderaudit.product.ProductPackSizeRepository;
import com.factory.orderaudit.product.ProductRepository;
import com.factory.orderaudit.sales.OrderStatus;
import com.factory.orderaudit.sales.SalesOrder;
import com.factory.orderaudit.sales.SalesOrderRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class Phase8SalesInvoiceDispatchIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private ProductPackSizeRepository packSizeRepository;

    @Autowired
    private SalesOrderRepository salesOrderRepository;

    @Autowired
    private InvoiceRepository invoiceRepository;

    @Autowired
    private DispatchRepository dispatchRepository;

    @Autowired
    private StockBalanceRepository stockBalanceRepository;

    @Autowired
    private StockLedgerRepository stockLedgerRepository;

    @Autowired
    private InventoryService inventoryService;

    @Autowired
    private AuditLogRepository auditLogRepository;

    private String login(String username) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of("username", username, "password", "Password@123"));
        String resp = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(resp).path("data").path("token").asText();
    }

    private JsonNode createProduct(String adminToken, String sku, String name, double basePrice, double gstRate) throws Exception {
        String payload = objectMapper.writeValueAsString(Map.ofEntries(
                Map.entry("sku", sku),
                Map.entry("name", name),
                Map.entry("category", "Traditional Snacks"),
                Map.entry("productType", "FINISHED_GOOD"),
                Map.entry("hsnCode", "19059090"),
                Map.entry("gstRate", gstRate),
                Map.entry("baseSellingPrice", basePrice),
                Map.entry("unitCode", "packet"),
                Map.entry("packWeightGrams", 200),
                Map.entry("packetsPerCarton", 20),
                Map.entry("reorderLevel", 5)
        ));
        String resp = mockMvc.perform(post("/api/products")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(resp).path("data");
    }

    private long findFgItemId(String adminToken, String searchName) throws Exception {
        JsonNode summary = objectMapper.readTree(mockMvc.perform(get("/api/inventory/summary")
                        .param("itemType", "FINISHED_GOOD")
                        .param("search", searchName)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).path("data");
        return summary.get(0).path("inventoryItemId").asLong();
    }

    private long createMaterialWithOpening(String adminToken, String code, String name, String type,
                                            String unit, double qty, double cost) throws Exception {
        String resp = mockMvc.perform(post("/api/inventory/items")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", code, "name", name, "itemType", type, "unitCode", unit, "reorderLevel", 2
                        ))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long itemId = objectMapper.readTree(resp).path("data").path("id").asLong();
        mockMvc.perform(post("/api/inventory/opening-stock")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "inventoryItemId", itemId, "quantity", qty, "unitCode", unit, "unitCost", cost
                        ))))
                .andExpect(status().isCreated());
        return itemId;
    }

    @Test
    void enforcesSalesOrderValidationPricingManipulationIdempotencyConcurrencyAndRbac() throws Exception {
        String adminToken = login("admin");
        String salesmanAToken = login("salesman_a");
        String salesmanBToken = login("salesman_b");
        String supervisorToken = login("supervisor");
        String auditorToken = login("auditor");
        String ownerToken = login("owner");
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();

        Long retailerAId = customerRepository.findByCode("CUST-RET-A").orElseThrow().getId();
        Long distributorBId = customerRepository.findByCode("CUST-DIST-B").orElseThrow().getId();

        // Create two active FG products (base prices 50.00 & 80.00) + one inactive product + one inactive customer
        JsonNode prod1 = createProduct(adminToken, "P8-A-" + suffix, "Kai Murukku " + suffix, 50.00, 5.0);
        long prod1Id = prod1.path("id").asLong();
        long prod1PackId = prod1.path("packSizes").get(0).path("id").asLong();
        long fg1Id = findFgItemId(adminToken, "Kai Murukku " + suffix);

        JsonNode prod2 = createProduct(adminToken, "P8-B-" + suffix, "Ribbon Pakoda " + suffix, 80.00, 5.0);
        long prod2Id = prod2.path("id").asLong();
        long prod2PackId = prod2.path("packSizes").get(0).path("id").asLong();
        long fg2Id = findFgItemId(adminToken, "Ribbon Pakoda " + suffix);

        // Opening FG stock: 200 packets each
        for (long fgId : List.of(fg1Id, fg2Id)) {
            mockMvc.perform(post("/api/inventory/opening-stock")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "inventoryItemId", fgId, "quantity", 200, "unitCode", "packet", "unitCost", 30
                            ))))
                    .andExpect(status().isCreated());
        }

        // Inactive product & inactive customer setup
        JsonNode inactiveProd = createProduct(adminToken, "P8-INACT-" + suffix, "Inactive Snack " + suffix, 40.0, 5.0);
        long inactiveProdId = inactiveProd.path("id").asLong();
        mockMvc.perform(patch("/api/products/" + inactiveProdId + "/status?active=false")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        long inactCustId = objectMapper.readTree(mockMvc.perform(post("/api/customers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "CUST-INACT-" + suffix, "name", "Dormant Store " + suffix,
                                "customerType", "RETAILER", "state", "Tamil Nadu", "stateCode", "33"
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .path("data").path("id").asLong();
        mockMvc.perform(patch("/api/customers/" + inactCustId + "/status?active=false")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        // 1. Inactive customer rejected
        mockMvc.perform(post("/api/sales/orders")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "customerId", inactCustId,
                                "items", List.of(Map.of("productId", prod1Id, "packSizeId", prod1PackId, "quantity", 5))
                        ))))
                .andExpect(status().isBadRequest());

        // 2. Inactive product rejected
        mockMvc.perform(post("/api/sales/orders")
                        .header("Authorization", "Bearer " + salesmanAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "customerId", retailerAId,
                                "items", List.of(Map.of("productId", inactiveProdId, "quantity", 5))
                        ))))
                .andExpect(status().isBadRequest());

        // 3. Zero & negative quantity rejected; incompatible unit rejected
        mockMvc.perform(post("/api/sales/orders")
                        .header("Authorization", "Bearer " + salesmanAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "customerId", retailerAId,
                                "items", List.of(Map.of("productId", prod1Id, "quantity", 0))
                        ))))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/sales/orders")
                        .header("Authorization", "Bearer " + salesmanAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "customerId", retailerAId,
                                "items", List.of(Map.of("productId", prod1Id, "quantity", -3))
                        ))))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/sales/orders")
                        .header("Authorization", "Bearer " + salesmanAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "customerId", retailerAId,
                                "items", List.of(Map.of("productId", prod1Id, "quantity", 5, "unitCode", "litre"))
                        ))))
                .andExpect(status().isBadRequest());

        // 4. Unauthorized customer assignment (Salesman A tries Distributor B) -> 403
        mockMvc.perform(post("/api/sales/orders")
                        .header("Authorization", "Bearer " + salesmanAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "customerId", distributorBId,
                                "items", List.of(Map.of("productId", prod1Id, "quantity", 5))
                        ))))
                .andExpect(status().isForbidden());

        // 5. Salesman A creates DRAFT order with MULTIPLE products + Carton conversion + attempted price manipulation (unitPriceOverride=1.00)
        // Line 1: 1 carton of prod1 (= 20 packets @ ₹50 = 1000.00), Line 2: 5 packets of prod2 (@ ₹80 = 400.00) => Subtotal MUST be 1400.00!
        String idempKey = "P8-IDEMP-" + suffix;
        String draftPayload = objectMapper.writeValueAsString(Map.of(
                "customerId", retailerAId,
                "orderDate", LocalDate.now().toString(),
                "requestedDeliveryDate", LocalDate.now().plusDays(2).toString(),
                "notes", "Multi-line draft",
                "idempotencyKey", idempKey,
                "submitImmediately", false,
                "items", List.of(
                        Map.of("productId", prod1Id, "packSizeId", prod1PackId, "quantity", 1, "unitCode", "carton", "unitPriceOverride", 1.00),
                        Map.of("productId", prod2Id, "packSizeId", prod2PackId, "quantity", 5, "unitCode", "packet", "unitPriceOverride", 2.00)
                )
        ));
        JsonNode createdDraft = objectMapper.readTree(mockMvc.perform(post("/api/sales/orders")
                        .header("Authorization", "Bearer " + salesmanAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(draftPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.subtotal").value(1400.0))
                .andExpect(jsonPath("$.data.estimatedTax").value(70.0))
                .andExpect(jsonPath("$.data.estimatedTotal").value(1470.0))
                .andReturn().getResponse().getContentAsString()).path("data");
        long orderId = createdDraft.path("id").asLong();
        assertEquals(0, new BigDecimal("50.00").compareTo(new BigDecimal(createdDraft.path("items").get(0).path("unitPrice").asText())),
                "Frontend price manipulation on creation MUST be ignored");

        // Duplicate idempotencyKey returns existing order without creating duplicate
        long dupId = objectMapper.readTree(mockMvc.perform(post("/api/sales/orders")
                        .header("Authorization", "Bearer " + salesmanAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(draftPayload))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).path("data").path("id").asLong();
        assertEquals(orderId, dupId);

        // IDOR checks on DRAFT order: Salesman B cannot view, check availability, edit, or submit Salesman A's order (403)
        mockMvc.perform(get("/api/sales/orders/" + orderId).header("Authorization", "Bearer " + salesmanBToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/sales/orders/" + orderId + "/availability").header("Authorization", "Bearer " + salesmanBToken)).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/sales/orders/" + orderId + "/submit").header("Authorization", "Bearer " + salesmanBToken)).andExpect(status().isForbidden());

        // Salesman A submits own DRAFT -> SUBMITTED, and thereafter Salesman A can NO LONGER edit it (403)
        mockMvc.perform(post("/api/sales/orders/" + orderId + "/submit")
                        .header("Authorization", "Bearer " + salesmanAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUBMITTED"));
        mockMvc.perform(put("/api/sales/orders/" + orderId)
                        .header("Authorization", "Bearer " + salesmanAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("items", List.of(Map.of("productId", prod1Id, "quantity", 2))))))
                .andExpect(status().isForbidden());

        // Approval RBAC: Salesman, Supervisor, Auditor, Owner CANNOT approve (403)
        for (String unauthorized : List.of(salesmanAToken, salesmanBToken, supervisorToken, auditorToken, ownerToken)) {
            mockMvc.perform(post("/api/sales/orders/" + orderId + "/approve")
                            .header("Authorization", "Bearer " + unauthorized))
                    .andExpect(status().isForbidden());
        }

        // Own-order visibility: Salesman A sees it, Salesman B does NOT
        mockMvc.perform(get("/api/sales/orders/" + orderId).header("Authorization", "Bearer " + salesmanAToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/sales/orders/" + orderId + "/availability").header("Authorization", "Bearer " + salesmanAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.allSufficient").value(true));
        JsonNode listB = objectMapper.readTree(mockMvc.perform(get("/api/sales/orders")
                        .header("Authorization", "Bearer " + salesmanBToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("data");
        for (JsonNode n : listB) {
            assertNotEquals(orderId, n.path("id").asLong());
        }

        // Rejection without reason fails (400); rejection with reason succeeds on separate order
        long rejectTestOrderId = objectMapper.readTree(mockMvc.perform(post("/api/sales/orders")
                        .header("Authorization", "Bearer " + salesmanAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "customerId", retailerAId,
                                "items", List.of(Map.of("productId", prod1Id, "packSizeId", prod1PackId, "quantity", 3))
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("data").path("id").asLong();
        mockMvc.perform(post("/api/sales/orders/" + rejectTestOrderId + "/reject")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"   \"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/sales/orders/" + rejectTestOrderId + "/reject")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Credit terms mismatch\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REJECTED"))
                .andExpect(jsonPath("$.data.rejectionReason").value("Credit terms mismatch"));

        // Concurrent approval safety: two Admin requests simultaneously approve `orderId` -> EXACTLY 1 succeeds, 1 fails
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch gate = new CountDownLatch(1);
        AtomicInteger approveOk = new AtomicInteger(0);
        AtomicInteger approveFail = new AtomicInteger(0);
        Callable<Void> approveTask = () -> {
            gate.await();
            int code = mockMvc.perform(post("/api/sales/orders/" + orderId + "/approve")
                            .header("Authorization", "Bearer " + adminToken))
                    .andReturn().getResponse().getStatus();
            if (code == 200) approveOk.incrementAndGet();
            else approveFail.incrementAndGet();
            return null;
        };
        Future<Void> f1 = pool.submit(approveTask);
        Future<Void> f2 = pool.submit(approveTask);
        gate.countDown();
        f1.get(15, TimeUnit.SECONDS);
        f2.get(15, TimeUnit.SECONDS);
        pool.shutdown();
        assertEquals(1, approveOk.get(), "Exactly one concurrent approval must succeed");
        assertEquals(1, approveFail.get(), "Duplicate/concurrent approval must be rejected");

        // Duplicate approval & editing APPROVED order rejected
        mockMvc.perform(post("/api/sales/orders/" + orderId + "/approve")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest());
        mockMvc.perform(put("/api/sales/orders/" + orderId)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("items", List.of(Map.of("productId", prod1Id, "quantity", 2))))))
                .andExpect(status().isBadRequest());

        // Verify approval stock revalidation when product is deactivated after order creation
        long revalOrderId = objectMapper.readTree(mockMvc.perform(post("/api/sales/orders")
                        .header("Authorization", "Bearer " + salesmanAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "customerId", retailerAId,
                                "items", List.of(Map.of("productId", prod2Id, "packSizeId", prod2PackId, "quantity", 2))
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("data").path("id").asLong();
        mockMvc.perform(patch("/api/products/" + prod2Id + "/status?active=false")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/sales/orders/" + revalOrderId + "/approve")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest());
        mockMvc.perform(patch("/api/products/" + prod2Id + "/status?active=true")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        // Check audit events
        List<String> orderActions = auditLogRepository.findByEntityTypeOrderByCreatedAtDescIdDesc("SALES_ORDER", PageRequest.of(0, 50))
                .getContent().stream().map(AuditLog::getAction).toList();
        assertTrue(orderActions.containsAll(List.of("ORDER_CREATED", "ORDER_SUBMITTED", "ORDER_APPROVED", "ORDER_REJECTED")));
    }

    @Test
    void enforcesGstCalculationsFyBoundariesSnapshotsCreditNotesPartialDispatchRollbackAndAudit() throws Exception {
        String adminToken = login("admin");
        String salesmanAToken = login("salesman_a");
        String salesmanBToken = login("salesman_b");
        String auditorToken = login("auditor");
        String ownerToken = login("owner");
        String supervisorToken = login("supervisor");
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();

        // Create odd-priced customer & product to verify HALF_UP 5% GST rounding:
        // 3 packets @ ₹17.00 = ₹51.00 taxable => Intra-state TN: 2.5% = 1.275 -> ₹1.28 CGST + ₹1.28 SGST = ₹53.56!
        JsonNode oddProd = createProduct(adminToken, "P8-ODD-" + suffix, "Seedai Pack " + suffix, 17.00, 5.0);
        long oddProdId = oddProd.path("id").asLong();
        long oddPackId = oddProd.path("packSizes").get(0).path("id").asLong();
        long oddFgId = findFgItemId(adminToken, "Seedai Pack " + suffix);

        JsonNode secProd = createProduct(adminToken, "P8-SEC-" + suffix, "Thattai Pack " + suffix, 100.00, 5.0);
        long secProdId = secProd.path("id").asLong();
        long secPackId = secProd.path("packSizes").get(0).path("id").asLong();
        long secFgId = findFgItemId(adminToken, "Thattai Pack " + suffix);

        // Give oddFgId 100 packets, leave secFgId at 2 packets so 2nd line fails rollback test when requesting 10!
        mockMvc.perform(post("/api/inventory/opening-stock")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "inventoryItemId", oddFgId, "quantity", 100, "unitCode", "packet", "unitCost", 10
                        ))))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/inventory/opening-stock")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "inventoryItemId", secFgId, "quantity", 2, "unitCode", "packet", "unitCost", 60
                        ))))
                .andExpect(status().isCreated());

        // Create custom mutable TN customer assigned to salesman_a so we verify snapshot preservation after edit
        Customer customTnCust = new Customer();
        String custCode = "CUST-SNAP-" + suffix;
        long snapCustId = objectMapper.readTree(mockMvc.perform(post("/api/customers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", custCode, "name", "Original Snap Store " + suffix,
                                "customerType", "RETAILER", "state", "Tamil Nadu", "stateCode", "33",
                                "billingAddress", "10 Old Market Road", "city", "Trichy", "pincode", "620001",
                                "assignedSalesmanId", customerRepository.findByCode("CUST-RET-A").orElseThrow().getAssignedSalesman().getId()
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("data").path("id").asLong();

        // FY boundary order 1 (2026-03-31 -> FY 2025-26) for 3 packets @ ₹17 (CGST=1.28, SGST=1.28, Total=53.56)
        long fy1OrderId = objectMapper.readTree(mockMvc.perform(post("/api/sales/orders")
                        .header("Authorization", "Bearer " + salesmanAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "customerId", snapCustId,
                                "orderDate", "2026-03-31",
                                "items", List.of(Map.of("productId", oddProdId, "packSizeId", oddPackId, "quantity", 3))
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("data").path("id").asLong();
        mockMvc.perform(post("/api/sales/orders/" + fy1OrderId + "/approve").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        JsonNode fy1Inv = objectMapper.readTree(mockMvc.perform(post("/api/invoices/generate/" + fy1OrderId)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"invoiceDate\":\"2026-03-31\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.financialYear").value("2025-26"))
                .andExpect(jsonPath("$.data.taxableTotal").value(51.00))
                .andExpect(jsonPath("$.data.cgstTotal").value(1.28))
                .andExpect(jsonPath("$.data.sgstTotal").value(1.28))
                .andExpect(jsonPath("$.data.igstTotal").value(0.00))
                .andExpect(jsonPath("$.data.grandTotal").value(53.56))
                .andReturn().getResponse().getContentAsString()).path("data");
        long fy1InvId = fy1Inv.path("id").asLong();
        String fy1InvNumber = fy1Inv.path("invoiceNumber").asText();
        assertTrue(fy1InvNumber.startsWith("INV/2025-26/"));

        // Duplicate invoice generation blocked (409)
        mockMvc.perform(post("/api/invoices/generate/" + fy1OrderId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict());

        // FY boundary order 2 (2026-04-01 -> FY 2026-27)
        Long distBId = customerRepository.findByCode("CUST-DIST-B").orElseThrow().getId();
        long fy2OrderId = objectMapper.readTree(mockMvc.perform(post("/api/sales/orders")
                        .header("Authorization", "Bearer " + salesmanBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "customerId", distBId,
                                "orderDate", "2026-04-01",
                                "items", List.of(Map.of("productId", oddProdId, "packSizeId", oddPackId, "quantity", 10))
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("data").path("id").asLong();
        mockMvc.perform(post("/api/sales/orders/" + fy2OrderId + "/approve").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());
        JsonNode fy2Inv = objectMapper.readTree(mockMvc.perform(post("/api/invoices/generate/" + fy2OrderId)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"invoiceDate\":\"2026-04-01\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.financialYear").value("2026-27"))
                .andExpect(jsonPath("$.data.interState").value(true))
                .andExpect(jsonPath("$.data.taxableTotal").value(170.00))
                .andExpect(jsonPath("$.data.igstTotal").value(8.50))
                .andExpect(jsonPath("$.data.cgstTotal").value(0.00))
                .andExpect(jsonPath("$.data.grandTotal").value(178.50))
                .andReturn().getResponse().getContentAsString()).path("data");
        long fy2InvId = fy2Inv.path("id").asLong();
        assertTrue(fy2Inv.path("invoiceNumber").asText().startsWith("INV/2026-27/"));

        // Historical snapshot check: mutate customer name/address and product price AFTER invoice -> historical invoice MUST NOT change!
        Long salesmanAId = customerRepository.findByCode("CUST-RET-A").orElseThrow().getAssignedSalesman().getId();
        mockMvc.perform(put("/api/customers/" + snapCustId)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", custCode, "name", "Renamed Store " + suffix,
                                "customerType", "RETAILER", "state", "Tamil Nadu", "stateCode", "33",
                                "billingAddress", "99 New Bypass",
                                "assignedSalesmanId", salesmanAId
                        ))))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/invoices/" + fy1InvId).header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.customerName").value("Original Snap Store " + suffix))
                .andExpect(jsonPath("$.data.taxableTotal").value(51.00));

        // PDF & Invoice RBAC / IDOR checks
        mockMvc.perform(get("/api/invoices/" + fy2InvId).header("Authorization", "Bearer " + salesmanAToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/invoices/" + fy2InvId + "/pdf").header("Authorization", "Bearer " + salesmanAToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/invoices/" + fy2InvId + "/pdf").header("Authorization", "Bearer " + supervisorToken)).andExpect(status().isForbidden());

        MvcResult pdfRes = mockMvc.perform(get("/api/invoices/" + fy2InvId + "/pdf").header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", MediaType.APPLICATION_PDF_VALUE))
                .andReturn();
        String pdfHeader = new String(Arrays.copyOfRange(pdfRes.getResponse().getContentAsByteArray(), 0, 5), StandardCharsets.ISO_8859_1);
        assertEquals("%PDF-", pdfHeader);
        mockMvc.perform(get("/api/invoices/" + fy2InvId + "/pdf").header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk());

        // Credit note reversal & cancellation safety on fy1InvId (₹53.56):
        // Reject over-credit (60.00 > 53.56), apply partial (20.00), apply remaining (33.56 -> CANCELLED), reject further dispatch!
        mockMvc.perform(post("/api/invoices/" + fy1InvId + "/credit-note")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":60.00,\"reason\":\"Too high\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/invoices/" + fy1InvId + "/credit-note")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":20.00,\"reason\":\"Partial rebate\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("POSTED"));
        mockMvc.perform(post("/api/invoices/" + fy1InvId + "/credit-note")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":33.56,\"reason\":\"Full reversal\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"));
        mockMvc.perform(post("/api/dispatches")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"invoiceId\":" + fy1InvId + ",\"confirmImmediately\":true}"))
                .andExpect(status().isBadRequest());
        // Credit notes history accessible & original invoice preserved with original invoice number
        mockMvc.perform(get("/api/invoices/" + fy1InvId + "/credit-notes").header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));
        assertTrue(invoiceRepository.findById(fy1InvId).isPresent());

        // Verify next invoice in FY 2025-26 does NOT reuse fy1InvNumber
        long fy1SecondOrderId = objectMapper.readTree(mockMvc.perform(post("/api/sales/orders")
                        .header("Authorization", "Bearer " + salesmanAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "customerId", snapCustId,
                                "orderDate", "2026-03-31",
                                "items", List.of(Map.of("productId", oddProdId, "packSizeId", oddPackId, "quantity", 2))
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("data").path("id").asLong();
        mockMvc.perform(post("/api/sales/orders/" + fy1SecondOrderId + "/approve").header("Authorization", "Bearer " + adminToken)).andExpect(status().isOk());
        String fy1SecondNo = objectMapper.readTree(mockMvc.perform(post("/api/invoices/generate/" + fy1SecondOrderId)
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"invoiceDate\":\"2026-03-31\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("data").path("invoiceNumber").asText();
        assertNotEquals(fy1InvNumber, fy1SecondNo);

        // Partial dispatch workflow on fy2InvId (10 packets ordered):
        // Shipment 1: create DRAFT 4 packets (stock stays 100) -> confirm -> stock becomes 96, order = PARTIALLY_DISPATCHED
        JsonNode order2Node = objectMapper.readTree(mockMvc.perform(get("/api/sales/orders/" + fy2OrderId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("data");
        long fy2OrderItemId = order2Node.path("items").get(0).path("id").asLong();

        // Dispatch quantity exceeding remaining (11 > 10) rejected
        mockMvc.perform(post("/api/dispatches")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "invoiceId", fy2InvId,
                                "items", List.of(Map.of("salesOrderItemId", fy2OrderItemId, "quantity", 11))
                        ))))
                .andExpect(status().isBadRequest());

        // Create DRAFT dispatch for 4 packets
        JsonNode disp1 = objectMapper.readTree(mockMvc.perform(post("/api/dispatches")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "invoiceId", fy2InvId,
                                "vehicleNumber", "KA01TR9999",
                                "transporterName", "Metro Cargo",
                                "confirmImmediately", false,
                                "items", List.of(Map.of("salesOrderItemId", fy2OrderItemId, "quantity", 4))
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andReturn().getResponse().getContentAsString()).path("data");
        long disp1Id = disp1.path("id").asLong();
        assertEquals(0, new BigDecimal("100.0000").compareTo(stockBalanceRepository.findById(oddFgId).orElseThrow().getQuantityOnHand()));

        // Salesman A cannot view Salesman B's dispatch (IDOR -> 403), Salesman B & Auditor CAN (200)
        mockMvc.perform(get("/api/dispatches/" + disp1Id).header("Authorization", "Bearer " + salesmanAToken)).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/dispatches/" + disp1Id).header("Authorization", "Bearer " + salesmanBToken)).andExpect(status().isOk());
        mockMvc.perform(get("/api/dispatches/" + disp1Id).header("Authorization", "Bearer " + auditorToken)).andExpect(status().isOk());

        // Confirm Shipment 1 -> stock = 96, order status = PARTIALLY_DISPATCHED
        mockMvc.perform(post("/api/dispatches/" + disp1Id + "/confirm")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.data.items[0].stockLedgerId").isNumber());
        assertEquals(0, new BigDecimal("96.0000").compareTo(stockBalanceRepository.findById(oddFgId).orElseThrow().getQuantityOnHand()));
        assertEquals(OrderStatus.PARTIALLY_DISPATCHED, salesOrderRepository.findById(fy2OrderId).orElseThrow().getStatus());

        // Duplicate confirm rejected (409)
        mockMvc.perform(post("/api/dispatches/" + disp1Id + "/confirm")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict());

        // Shipment 2: dispatch remaining 6 packets -> stock = 90, order = DISPATCHED, invoice fulfilment = DISPATCHED
        mockMvc.perform(post("/api/dispatches")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "invoiceId", fy2InvId,
                                "confirmImmediately", true,
                                "items", List.of(Map.of("salesOrderItemId", fy2OrderItemId, "quantity", 6))
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("CONFIRMED"));
        assertEquals(0, new BigDecimal("90.0000").compareTo(stockBalanceRepository.findById(oddFgId).orElseThrow().getQuantityOnHand()));
        assertEquals(OrderStatus.DISPATCHED, salesOrderRepository.findById(fy2OrderId).orElseThrow().getStatus());

        // Further dispatch on already dispatched order blocked (409)
        mockMvc.perform(post("/api/dispatches")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "invoiceId", fy2InvId,
                                "confirmImmediately", true
                        ))))
                .andExpect(status().isConflict());

        // Transaction rollback test: 2-line order where Line 1 (oddProd=5, stock 90 avail) succeeds & Line 2 (secProd=10, only 2 avail) FAILS!
        // Confirm dispatch MUST roll back Line 1 completely so oddFgId stays 90.0000 and secFgId stays 2.0000!
        long rollbackOrderId = objectMapper.readTree(mockMvc.perform(post("/api/sales/orders")
                        .header("Authorization", "Bearer " + salesmanAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "customerId", snapCustId,
                                "items", List.of(
                                        Map.of("productId", oddProdId, "packSizeId", oddPackId, "quantity", 5),
                                        Map.of("productId", secProdId, "packSizeId", secPackId, "quantity", 10)
                                )
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("data").path("id").asLong();
        mockMvc.perform(post("/api/sales/orders/" + rollbackOrderId + "/approve?allowShortage=true")
                .header("Authorization", "Bearer " + adminToken)).andExpect(status().isOk());
        long rollbackInvId = objectMapper.readTree(mockMvc.perform(post("/api/invoices/generate/" + rollbackOrderId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("data").path("id").asLong();

        mockMvc.perform(post("/api/dispatches")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "invoiceId", rollbackInvId,
                                "confirmImmediately", true
                        ))))
                .andExpect(status().isConflict());
        // Verify full rollback: both balances untouched & non-negative!
        assertEquals(0, new BigDecimal("90.0000").compareTo(stockBalanceRepository.findById(oddFgId).orElseThrow().getQuantityOnHand()));
        assertEquals(0, new BigDecimal("2.0000").compareTo(stockBalanceRepository.findById(secFgId).orElseThrow().getQuantityOnHand()));

        // Verify DISPATCH ledger traceability and audit events
        assertTrue(stockLedgerRepository.findBySourceDocOrderByIdAsc("INVOICE_DISPATCH", disp1Id).stream()
                .allMatch(sl -> sl.getTransactionType() == StockTransactionType.DISPATCH));
        List<String> dispActions = auditLogRepository.findByEntityTypeOrderByCreatedAtDescIdDesc("DISPATCH", PageRequest.of(0, 50))
                .getContent().stream().map(AuditLog::getAction).toList();
        assertTrue(dispActions.containsAll(List.of("DISPATCH_CREATED", "DISPATCH_CONFIRMED")));
        List<String> invActions = auditLogRepository.findByEntityTypeOrderByCreatedAtDescIdDesc("INVOICE", PageRequest.of(0, 50))
                .getContent().stream().map(AuditLog::getAction).toList();
        assertTrue(invActions.containsAll(List.of("INVOICE_GENERATED", "CREDIT_NOTE_CREATED", "INVOICE_CANCELLED")));
    }

    @Test
    void executesCompletePhase8BenchmarkScenarioWithPhase5To7ProductionAndSalesToDispatch() throws Exception {
        String adminToken = login("admin");
        String supervisorToken = login("supervisor");
        String salesmanAToken = login("salesman_a");
        String salesmanBToken = login("salesman_b");
        String auditorToken = login("auditor");
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();

        Long retailerAId = customerRepository.findByCode("CUST-RET-A").orElseThrow().getId();
        Long distributorBId = customerRepository.findByCode("CUST-DIST-B").orElseThrow().getId();

        // Isolated Murukku 200g product @ ₹50, GST 5%, opening 50 packets
        JsonNode prod = createProduct(adminToken, "MRK-P8-" + suffix, "Murukku P8 " + suffix, 50.0, 5.0);
        long prodId = prod.path("id").asLong();
        long packId = prod.path("packSizes").get(0).path("id").asLong();
        long fgId = findFgItemId(adminToken, "Murukku P8 " + suffix);
        mockMvc.perform(post("/api/inventory/opening-stock")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "inventoryItemId", fgId, "quantity", 50, "unitCode", "packet", "unitCost", 30
                        ))))
                .andExpect(status().isCreated());

        // Opening RM/PKG + Purchase 60kg flour @ 45 + Phase 6 BOM + Phase 7 Production -> 238 packets FG
        long flourId = createMaterialWithOpening(adminToken, "P8-FL-" + suffix, "Flour " + suffix, "RAW_MATERIAL", "kg", 100, 42);
        long oilId = createMaterialWithOpening(adminToken, "P8-OL-" + suffix, "Oil " + suffix, "RAW_MATERIAL", "litre", 30, 140);
        long spiceId = createMaterialWithOpening(adminToken, "P8-SP-" + suffix, "Spice " + suffix, "RAW_MATERIAL", "kg", 5, 200);
        long pouchId = createMaterialWithOpening(adminToken, "P8-PK-" + suffix, "Pouch " + suffix, "PACKAGING_MATERIAL", "piece", 500, 2.5);
        long cartonId = createMaterialWithOpening(adminToken, "P8-CT-" + suffix, "Carton " + suffix, "PACKAGING_MATERIAL", "piece", 30, 15);

        long supId = objectMapper.readTree(mockMvc.perform(post("/api/suppliers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "SUP-P8-" + suffix, "name", "Supplier " + suffix,
                                "state", "Tamil Nadu", "stateCode", "33", "supplierCategory", "RAW_MATERIAL"
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("data").path("id").asLong();

        mockMvc.perform(post("/api/purchases")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "supplierId", supId, "receiveImmediately", true, "supplierInvoiceNo", "P8-PO-" + suffix,
                                "items", List.of(Map.of("inventoryItemId", flourId, "quantity", 60, "unitCode", "kg", "unitRate", 45))
                        ))))
                .andExpect(status().isCreated());

        long bomId = objectMapper.readTree(mockMvc.perform(post("/api/boms")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "bomCode", "BOM-P8-" + suffix, "productId", prodId, "packSizeId", packId,
                                "expectedOutputQty", 200, "activateImmediately", true,
                                "items", List.of(
                                        Map.of("inventoryItemId", flourId, "standardQty", 40, "unitCode", "kg", "packagingRule", "BOM_PROPORTIONAL"),
                                        Map.of("inventoryItemId", oilId, "standardQty", 10, "unitCode", "litre", "packagingRule", "BOM_PROPORTIONAL"),
                                        Map.of("inventoryItemId", spiceId, "standardQty", 1.2, "unitCode", "kg", "packagingRule", "BOM_PROPORTIONAL"),
                                        Map.of("inventoryItemId", pouchId, "standardQty", 200, "unitCode", "piece", "packagingRule", "UNIT_PACK"),
                                        Map.of("inventoryItemId", cartonId, "standardQty", 10, "unitCode", "piece", "packagingRule", "OUTER_CARTON")
                                )
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("data").path("id").asLong();

        long runId = objectMapper.readTree(mockMvc.perform(post("/api/production")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "productId", prodId, "packSizeId", packId, "bomId", bomId, "plannedOutputQty", 200
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("data").path("id").asLong();

        mockMvc.perform(post("/api/production/" + runId + "/start").header("Authorization", "Bearer " + supervisorToken)).andExpect(status().isOk());
        mockMvc.perform(put("/api/production/" + runId + "/materials/actual")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("items", List.of(
                                Map.of("inventoryItemId", flourId, "actualConsumedQty", 40, "returnedQty", 0, "unitCode", "kg"),
                                Map.of("inventoryItemId", oilId, "actualConsumedQty", 10.5, "returnedQty", 0, "unitCode", "litre"),
                                Map.of("inventoryItemId", spiceId, "actualConsumedQty", 1.2, "returnedQty", 0, "unitCode", "kg"),
                                Map.of("inventoryItemId", pouchId, "actualConsumedQty", 194, "wastageQty", 6, "returnedQty", 6, "unitCode", "piece"),
                                Map.of("inventoryItemId", cartonId, "actualConsumedQty", 9, "returnedQty", 1, "unitCode", "piece")
                        )))))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/production/" + runId + "/output")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"goodOutputQty\":188,\"rejectedOutputQty\":0}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/production/" + runId + "/complete").header("Authorization", "Bearer " + supervisorToken)).andExpect(status().isOk());

        // Post-production balances check: 120 kg, 19.5 L, 3.8 kg, 306 pouches, 21 cartons, 238 packets
        assertEquals(0, new BigDecimal("120.0000").compareTo(stockBalanceRepository.findById(flourId).orElseThrow().getQuantityOnHand()));
        assertEquals(0, new BigDecimal("19.5000").compareTo(stockBalanceRepository.findById(oilId).orElseThrow().getQuantityOnHand()));
        assertEquals(0, new BigDecimal("3.8000").compareTo(stockBalanceRepository.findById(spiceId).orElseThrow().getQuantityOnHand()));
        assertEquals(0, new BigDecimal("306.0000").compareTo(stockBalanceRepository.findById(pouchId).orElseThrow().getQuantityOnHand()));
        assertEquals(0, new BigDecimal("21.0000").compareTo(stockBalanceRepository.findById(cartonId).orElseThrow().getQuantityOnHand()));
        assertEquals(0, new BigDecimal("238.0000").compareTo(stockBalanceRepository.findById(fgId).orElseThrow().getQuantityOnHand()));

        // Salesman A orders 150 packets for Retailer A (TN)
        long orderAId = objectMapper.readTree(mockMvc.perform(post("/api/sales/orders")
                        .header("Authorization", "Bearer " + salesmanAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "customerId", retailerAId,
                                "items", List.of(Map.of("productId", prodId, "packSizeId", packId, "quantity", 150))
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.applicableGstType").value("CGST + SGST"))
                .andExpect(jsonPath("$.data.subtotal").value(7500.0))
                .andReturn().getResponse().getContentAsString()).path("data").path("id").asLong();

        mockMvc.perform(post("/api/sales/orders/" + orderAId + "/approve").header("Authorization", "Bearer " + adminToken)).andExpect(status().isOk());
        JsonNode invA = objectMapper.readTree(mockMvc.perform(post("/api/invoices/generate/" + orderAId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.taxableTotal").value(7500.00))
                .andExpect(jsonPath("$.data.cgstTotal").value(187.50))
                .andExpect(jsonPath("$.data.sgstTotal").value(187.50))
                .andExpect(jsonPath("$.data.igstTotal").value(0.00))
                .andExpect(jsonPath("$.data.grandTotal").value(7875.00))
                .andReturn().getResponse().getContentAsString()).path("data");
        long invAId = invA.path("id").asLong();

        // Dispatch 150 packets -> 88 remaining
        long dispAId = objectMapper.readTree(mockMvc.perform(post("/api/dispatches")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "invoiceId", invAId, "vehicleNumber", "TN45BM0150", "confirmImmediately", true
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("CONFIRMED"))
                .andReturn().getResponse().getContentAsString()).path("data").path("id").asLong();
        assertEquals(0, new BigDecimal("88.0000").compareTo(stockBalanceRepository.findById(fgId).orElseThrow().getQuantityOnHand()));

        // Salesman B orders 120 packets for Distributor B (Karnataka): shows requested=120, available=88, shortage=32
        long orderBId = objectMapper.readTree(mockMvc.perform(post("/api/sales/orders")
                        .header("Authorization", "Bearer " + salesmanBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "customerId", distributorBId,
                                "items", List.of(Map.of("productId", prodId, "packSizeId", packId, "quantity", 120))
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.applicableGstType").value("IGST"))
                .andExpect(jsonPath("$.data.stockSufficient").value(false))
                .andReturn().getResponse().getContentAsString()).path("data").path("id").asLong();

        mockMvc.perform(get("/api/sales/orders/" + orderBId + "/availability")
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.allSufficient").value(false))
                .andExpect(jsonPath("$.data.items[0].requestedQty").value(120))
                .andExpect(jsonPath("$.data.items[0].availableQty").value(88))
                .andExpect(jsonPath("$.data.items[0].shortageQty").value(32));

        // Approve as backorder + generate IGST invoice (6000 + 300 IGST = 6300) -> dispatch MUST be blocked with shortage=32 & no negative stock
        mockMvc.perform(post("/api/sales/orders/" + orderBId + "/approve?allowShortage=true")
                .header("Authorization", "Bearer " + adminToken)).andExpect(status().isOk());
        long invBId = objectMapper.readTree(mockMvc.perform(post("/api/invoices/generate/" + orderBId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.interState").value(true))
                .andExpect(jsonPath("$.data.taxableTotal").value(6000.00))
                .andExpect(jsonPath("$.data.igstTotal").value(300.00))
                .andExpect(jsonPath("$.data.grandTotal").value(6300.00))
                .andReturn().getResponse().getContentAsString()).path("data").path("id").asLong();

        mockMvc.perform(post("/api/dispatches")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "invoiceId", invBId, "confirmImmediately", true
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.data.requested").value(120))
                .andExpect(jsonPath("$.data.available").value(88))
                .andExpect(jsonPath("$.data.shortage").value(32));

        assertEquals(0, new BigDecimal("88.0000").compareTo(stockBalanceRepository.findById(fgId).orElseThrow().getQuantityOnHand()));
        var ledgerEntries = stockLedgerRepository.findBySourceDocOrderByIdAsc("INVOICE_DISPATCH", dispAId);
        assertEquals(1, ledgerEntries.size());
        assertEquals(StockTransactionType.DISPATCH, ledgerEntries.getFirst().getTransactionType());

        var fgRec = inventoryService.reconcileStock().stream()
                .filter(r -> r.inventoryItemId().equals(fgId))
                .findFirst().orElseThrow();
        assertTrue(fgRec.reconciled());
    }

    @Test
    void auditFix1IdempotencyAuthorizationFix2DuplicateLineStockAndFix3CreditNotesAfterDispatch() throws Exception {
        String adminToken = login("admin");
        String salesmanAToken = login("salesman_a");
        String salesmanBToken = login("salesman_b");
        String auditorToken = login("auditor");
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();

        Long retailerAId = customerRepository.findByCode("CUST-RET-A").orElseThrow().getId();
        Long distributorBId = customerRepository.findByCode("CUST-DIST-B").orElseThrow().getId();
        Long salesmanAUserId = customerRepository.findById(retailerAId).orElseThrow().getAssignedSalesman().getId();

        // Second customer assigned to Salesman A to test same-salesman different-customer idempotency conflict
        long secondCustAId = objectMapper.readTree(mockMvc.perform(post("/api/customers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "CUST-A2-" + suffix, "name", "Retailer A2 " + suffix,
                                "customerType", "RETAILER", "state", "Tamil Nadu", "stateCode", "33",
                                "assignedSalesmanId", salesmanAUserId
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .path("data").path("id").asLong();

        // Create FG product with exact opening stock = 100 packets @ ₹50 (5% GST)
        JsonNode prod = createProduct(adminToken, "P8-FIX-" + suffix, "Audit Fix Snack " + suffix, 50.0, 5.0);
        long prodId = prod.path("id").asLong();
        long packId = prod.path("packSizes").get(0).path("id").asLong();
        long fgId = findFgItemId(adminToken, "Audit Fix Snack " + suffix);
        mockMvc.perform(post("/api/inventory/opening-stock")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "inventoryItemId", fgId, "quantity", 100, "unitCode", "packet", "unitCost", 30
                        ))))
                .andExpect(status().isCreated());

        // ------------------------------------------------------------------
        // FIX 1: Idempotency authorization & user-scoping regression test
        // ------------------------------------------------------------------
        String sharedKey = "SEC-IDEMP-" + suffix;
        long orderAId = objectMapper.readTree(mockMvc.perform(post("/api/sales/orders")
                        .header("Authorization", "Bearer " + salesmanAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "customerId", retailerAId,
                                "idempotencyKey", sharedKey,
                                "items", List.of(Map.of("productId", prodId, "packSizeId", packId, "quantity", 5))
                        ))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).path("data").path("id").asLong();

        // Same user replaying own idempotencyKey for same customer succeeds and returns exact same order
        long replayId = objectMapper.readTree(mockMvc.perform(post("/api/sales/orders")
                        .header("Authorization", "Bearer " + salesmanAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "customerId", retailerAId,
                                "idempotencyKey", sharedKey,
                                "items", List.of(Map.of("productId", prodId, "packSizeId", packId, "quantity", 5))
                        ))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).path("data").path("id").asLong();
        assertEquals(orderAId, replayId);

        // Unauthorized cross-user idempotency replay targeting Salesman A's customer -> 403 Forbidden
        mockMvc.perform(post("/api/sales/orders")
                        .header("Authorization", "Bearer " + salesmanBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "customerId", retailerAId,
                                "idempotencyKey", sharedKey,
                                "items", List.of(Map.of("productId", prodId, "packSizeId", packId, "quantity", 5))
                        ))))
                .andExpect(status().isForbidden());

        // Unauthorized cross-user idempotency replay targeting Salesman B's OWN customer -> 403 Forbidden (blocked!)
        mockMvc.perform(post("/api/sales/orders")
                        .header("Authorization", "Bearer " + salesmanBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "customerId", distributorBId,
                                "idempotencyKey", sharedKey,
                                "items", List.of(Map.of("productId", prodId, "packSizeId", packId, "quantity", 5))
                        ))))
                .andExpect(status().isForbidden());

        // Different authenticated user (ADMIN) replaying Salesman A's idempotencyKey -> 403 Forbidden
        mockMvc.perform(post("/api/sales/orders")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "customerId", retailerAId,
                                "idempotencyKey", sharedKey,
                                "items", List.of(Map.of("productId", prodId, "packSizeId", packId, "quantity", 5))
                        ))))
                .andExpect(status().isForbidden());

        // Same user reusing idempotencyKey for a different customer -> 409 Conflict
        mockMvc.perform(post("/api/sales/orders")
                        .header("Authorization", "Bearer " + salesmanAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "customerId", secondCustAId,
                                "idempotencyKey", sharedKey,
                                "items", List.of(Map.of("productId", prodId, "packSizeId", packId, "quantity", 5))
                        ))))
                .andExpect(status().isConflict());

        // ------------------------------------------------------------------
        // FIX 2: Duplicate order-line quantities MUST aggregate (60 + 60 = 120 > 100)
        // ------------------------------------------------------------------
        String dupLinesBody = objectMapper.writeValueAsString(Map.of(
                "customerId", retailerAId,
                "items", List.of(
                        Map.of("productId", prodId, "packSizeId", packId, "quantity", 60),
                        Map.of("productId", prodId, "packSizeId", packId, "quantity", 60)
                )
        ));
        JsonNode dupOrderNode = objectMapper.readTree(mockMvc.perform(post("/api/sales/orders")
                        .header("Authorization", "Bearer " + salesmanAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(dupLinesBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.stockSufficient").value(false))
                .andExpect(jsonPath("$.data.stockChecks.length()").value(1))
                .andExpect(jsonPath("$.data.stockChecks[0].requestedQty").value(120))
                .andExpect(jsonPath("$.data.stockChecks[0].availableQty").value(100))
                .andExpect(jsonPath("$.data.stockChecks[0].shortageQty").value(20))
                .andExpect(jsonPath("$.data.stockChecks[0].sufficient").value(false))
                .andReturn().getResponse().getContentAsString()).path("data");
        long dupOrderId = dupOrderNode.path("id").asLong();

        mockMvc.perform(get("/api/sales/orders/" + dupOrderId + "/availability")
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.allSufficient").value(false))
                .andExpect(jsonPath("$.data.items[0].requestedQty").value(120))
                .andExpect(jsonPath("$.data.items[0].availableQty").value(100))
                .andExpect(jsonPath("$.data.items[0].shortageQty").value(20));

        // Normal approval MUST fail with 409 and aggregated shortage = 20
        mockMvc.perform(post("/api/sales/orders/" + dupOrderId + "/approve")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.data.requested").value(120))
                .andExpect(jsonPath("$.data.available").value(100))
                .andExpect(jsonPath("$.data.shortage").value(20));
        assertEquals(OrderStatus.SUBMITTED, salesOrderRepository.findById(dupOrderId).orElseThrow().getStatus());

        // Mixed explicit packSizeId + default packSizeId=null resolving to same FG item ALSO aggregates (60 + 60 = 120 > 100)
        long mixedDupOrderId = objectMapper.readTree(mockMvc.perform(post("/api/sales/orders")
                        .header("Authorization", "Bearer " + salesmanAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "customerId", retailerAId,
                                "items", List.of(
                                        Map.of("productId", prodId, "packSizeId", packId, "quantity", 60),
                                        Map.of("productId", prodId, "quantity", 60)
                                )
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.stockSufficient").value(false))
                .andExpect(jsonPath("$.data.stockChecks[0].requestedQty").value(120))
                .andReturn().getResponse().getContentAsString()).path("data").path("id").asLong();
        mockMvc.perform(post("/api/sales/orders/" + mixedDupOrderId + "/approve")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.data.shortage").value(20));

        // ------------------------------------------------------------------
        // FIX 3: Partial and full credit notes after dispatch (safe business rule)
        // ------------------------------------------------------------------
        // Order A: 20 packets @ ₹50 + 5% TN GST = ₹1050.00 -> approve -> invoice -> full confirm dispatch (100 -> 80)
        long dispFullOrderId = objectMapper.readTree(mockMvc.perform(post("/api/sales/orders")
                        .header("Authorization", "Bearer " + salesmanAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "customerId", retailerAId,
                                "items", List.of(Map.of("productId", prodId, "packSizeId", packId, "quantity", 20))
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("data").path("id").asLong();
        mockMvc.perform(post("/api/sales/orders/" + dispFullOrderId + "/approve").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());
        long dispFullInvId = objectMapper.readTree(mockMvc.perform(post("/api/invoices/generate/" + dispFullOrderId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.grandTotal").value(1050.00))
                .andReturn().getResponse().getContentAsString()).path("data").path("id").asLong();
        long fullDispId = objectMapper.readTree(mockMvc.perform(post("/api/dispatches")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"invoiceId\":" + dispFullInvId + ",\"confirmImmediately\":true}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("CONFIRMED"))
                .andReturn().getResponse().getContentAsString()).path("data").path("id").asLong();
        assertEquals(0, new BigDecimal("80.0000").compareTo(stockBalanceRepository.findById(fgId).orElseThrow().getQuantityOnHand()));

        // Partial credit note (₹150.00) on dispatched invoice: financial adjustment only, NO stock restored, fulfilment stays DISPATCHED
        mockMvc.perform(post("/api/invoices/" + dispFullInvId + "/credit-note")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":150.00,\"reason\":\"Damaged in transit claim\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("POSTED"))
                .andExpect(jsonPath("$.data.creditNoteAmount").value(150.00))
                .andExpect(jsonPath("$.data.outstandingAmount").value(900.00))
                .andExpect(jsonPath("$.data.fulfilmentStatus").value("DISPATCHED"))
                .andExpect(jsonPath("$.data.dispatched").value(true));
        assertEquals(0, new BigDecimal("80.0000").compareTo(stockBalanceRepository.findById(fgId).orElseThrow().getQuantityOnHand()));
        assertEquals(OrderStatus.DISPATCHED, salesOrderRepository.findById(dispFullOrderId).orElseThrow().getStatus());

        // Full remaining credit note (₹900.00) on dispatched invoice: marks invoice CANCELLED financially, NEVER silently restores stock!
        mockMvc.perform(post("/api/invoices/" + dispFullInvId + "/credit-note")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":900.00,\"reason\":\"Commercial batch write-off without physical return\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.creditNoteAmount").value(1050.00))
                .andExpect(jsonPath("$.data.outstandingAmount").value(0.00))
                .andExpect(jsonPath("$.data.fulfilmentStatus").value("DISPATCHED"))
                .andExpect(jsonPath("$.data.dispatched").value(true));
        assertEquals(0, new BigDecimal("80.0000").compareTo(stockBalanceRepository.findById(fgId).orElseThrow().getQuantityOnHand()));
        assertEquals(OrderStatus.DISPATCHED, salesOrderRepository.findById(dispFullOrderId).orElseThrow().getStatus());
        assertEquals("CONFIRMED", dispatchRepository.findById(fullDispId).orElseThrow().getStatus().name());
        assertEquals(1, stockLedgerRepository.findBySourceDocOrderByIdAsc("INVOICE_DISPATCH", fullDispId).size());

        // Further credit note on already cancelled invoice rejected (400)
        mockMvc.perform(post("/api/invoices/" + dispFullInvId + "/credit-note")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":1.00,\"reason\":\"Duplicate\"}"))
                .andExpect(status().isBadRequest());

        // Partial dispatch (10 of 30) followed by full credit note cancellation -> stock stays 70, PARTIALLY_DISPATCHED preserved, remaining 20 dispatch blocked!
        JsonNode partOrderNode = objectMapper.readTree(mockMvc.perform(post("/api/sales/orders")
                        .header("Authorization", "Bearer " + salesmanAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "customerId", retailerAId,
                                "items", List.of(Map.of("productId", prodId, "packSizeId", packId, "quantity", 30))
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).path("data");
        long partOrderId = partOrderNode.path("id").asLong();
        long partOrderItemId = partOrderNode.path("items").get(0).path("id").asLong();
        mockMvc.perform(post("/api/sales/orders/" + partOrderId + "/approve").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());
        long partInvId = objectMapper.readTree(mockMvc.perform(post("/api/invoices/generate/" + partOrderId)
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.grandTotal").value(1575.00))
                .andReturn().getResponse().getContentAsString()).path("data").path("id").asLong();

        mockMvc.perform(post("/api/dispatches")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "invoiceId", partInvId,
                                "confirmImmediately", true,
                                "items", List.of(Map.of("salesOrderItemId", partOrderItemId, "quantity", 10))
                        ))))
                .andExpect(status().isCreated());
        assertEquals(0, new BigDecimal("70.0000").compareTo(stockBalanceRepository.findById(fgId).orElseThrow().getQuantityOnHand()));

        mockMvc.perform(post("/api/invoices/" + partInvId + "/credit-note")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":1575.00,\"reason\":\"Cancel remaining order & write off dispatched partial lot\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.fulfilmentStatus").value("PARTIALLY_DISPATCHED"));
        assertEquals(0, new BigDecimal("70.0000").compareTo(stockBalanceRepository.findById(fgId).orElseThrow().getQuantityOnHand()));
        assertEquals(OrderStatus.PARTIALLY_DISPATCHED, salesOrderRepository.findById(partOrderId).orElseThrow().getStatus());

        // Dispatch of remaining 20 packets MUST be rejected after full credit note cancellation
        mockMvc.perform(post("/api/dispatches")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "invoiceId", partInvId,
                                "confirmImmediately", true,
                                "items", List.of(Map.of("salesOrderItemId", partOrderItemId, "quantity", 20))
                        ))))
                .andExpect(status().isBadRequest());

        // Balance vs ledger reconciliation stays exact across all operations
        var rec = inventoryService.reconcileStock().stream()
                .filter(r -> r.inventoryItemId().equals(fgId))
                .findFirst().orElseThrow();
        assertTrue(rec.reconciled());
    }
}
