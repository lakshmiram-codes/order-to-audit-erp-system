package com.factory.orderaudit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class BenchmarkScenarioIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ObjectMapper objectMapper;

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
    void executesCompleteNineStepBenchmarkScenario() throws Exception {
        String adminToken = login("admin");
        String supervisorToken = login("supervisor");
        String salesmanAToken = login("salesman_a");
        String salesmanBToken = login("salesman_b");
        String auditorToken = login("auditor");
        String ownerToken = login("owner");

        // Discover seeded master IDs
        JsonNode summaryNode = objectMapper.readTree(mockMvc.perform(get("/api/inventory/summary")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).path("data");

        Map<String, Long> itemIds = new HashMap<>();
        for (JsonNode n : summaryNode) {
            itemIds.put(n.path("code").asText(), n.path("inventoryItemId").asLong());
        }
        Long flourId = itemIds.get("RM-FLOUR");
        Long oilId = itemIds.get("RM-OIL");
        Long spiceId = itemIds.get("RM-SPICE");

        JsonNode suppliers = objectMapper.readTree(mockMvc.perform(get("/api/suppliers")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).path("data");
        Long supplierId = suppliers.get(0).path("id").asLong();

        JsonNode products = objectMapper.readTree(mockMvc.perform(get("/api/products")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).path("data");
        Long murukkuId = products.get(0).path("id").asLong();

        JsonNode customersA = objectMapper.readTree(mockMvc.perform(get("/api/customers")
                        .header("Authorization", "Bearer " + salesmanAToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).path("data");
        assertEquals(1, customersA.size());
        Long retailerAId = customersA.get(0).path("id").asLong();

        JsonNode customersB = objectMapper.readTree(mockMvc.perform(get("/api/customers")
                        .header("Authorization", "Bearer " + salesmanBToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).path("data");
        assertEquals(1, customersB.size());
        Long distributorBId = customersB.get(0).path("id").asLong();

        // STEP 1: Purchase 60 kg flour at Rs 45/kg
        String purchaseBody = String.format("""
                {
                  "supplierId": %d,
                  "receiveImmediately": true,
                  "items": [
                    {"inventoryItemId": %d, "quantity": 60, "unitCode": "kg", "unitRate": 45.00}
                  ]
                }
                """, supplierId, flourId);
        mockMvc.perform(post("/api/purchases")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(purchaseBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("RECEIVED"))
                .andExpect(jsonPath("$.data.totalAmount").value(2700.00));

        // STEP 2: Start 1 batch Murukku production run and issue raw materials (40 kg flour, 10.5 L oil, 1.2 kg spice)
        String createRunBody = String.format("""
                {"productId": %d, "batchSize": 1, "notes": "Benchmark run"}
                """, murukkuId);
        JsonNode runNode = objectMapper.readTree(mockMvc.perform(post("/api/production-runs")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createRunBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.expectedOutputQty").value(200))
                .andReturn().getResponse().getContentAsString()).path("data");
        Long runId = runNode.path("id").asLong();

        String issueBody = String.format("""
                {
                  "items": [
                    {"inventoryItemId": %d, "issuedQty": 40, "unitCode": "kg"},
                    {"inventoryItemId": %d, "issuedQty": 10.5, "unitCode": "litre"},
                    {"inventoryItemId": %d, "issuedQty": 1.2, "unitCode": "kg"}
                  ]
                }
                """, flourId, oilId, spiceId);
        JsonNode issuedRun = objectMapper.readTree(mockMvc.perform(post("/api/production-runs/" + runId + "/issue-materials")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(issueBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.consumptionAlert").value(true))
                .andReturn().getResponse().getContentAsString()).path("data");

        // Verify oil variance is +5.00%
        boolean oilFlagged = false;
        for (JsonNode mi : issuedRun.path("materialIssues")) {
            if (mi.path("inventoryItemId").asLong() == oilId) {
                assertEquals(0, new BigDecimal("5.00").compareTo(new BigDecimal(mi.path("variancePct").asText())));
                assertTrue(mi.path("varianceFlagged").asBoolean());
                oilFlagged = true;
            }
        }
        assertTrue(oilFlagged);

        // STEP 3: Record 188 good packets, 6 damaged pouches, 9 cartons used
        String outputBody = """
                {
                  "goodOutputQty": 188,
                  "damagedPouchesQty": 6,
                  "cartonsUsed": 9,
                  "remarks": "Benchmark output"
                }
                """;
        mockMvc.perform(post("/api/production-runs/" + runId + "/record-output")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(outputBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("POSTED"))
                .andExpect(jsonPath("$.data.actualGoodOutput").value(188))
                .andExpect(jsonPath("$.data.yieldVariancePct").value(-6.0))
                .andExpect(jsonPath("$.data.yieldAlert").value(true));

        // Duplicate production posting must be prevented
        mockMvc.perform(post("/api/production-runs/" + runId + "/record-output")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(outputBody))
                .andExpect(status().isBadRequest());

        // Check closing balances after production: Flour=120, Oil=19.5, Spice=3.8, Pouches=306, Cartons=21, FG=238
        JsonNode postProdSummary = objectMapper.readTree(mockMvc.perform(get("/api/inventory/summary")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).path("data");
        Map<String, BigDecimal> qtyByCode = new HashMap<>();
        for (JsonNode n : postProdSummary) {
            qtyByCode.put(n.path("code").asText(), new BigDecimal(n.path("quantityOnHand").asText()));
        }
        assertEquals(0, new BigDecimal("120").compareTo(qtyByCode.get("RM-FLOUR")));
        assertEquals(0, new BigDecimal("19.5").compareTo(qtyByCode.get("RM-OIL")));
        assertEquals(0, new BigDecimal("3.8").compareTo(qtyByCode.get("RM-SPICE")));
        assertEquals(0, new BigDecimal("306").compareTo(qtyByCode.get("PKG-POUCH-200G")));
        assertEquals(0, new BigDecimal("21").compareTo(qtyByCode.get("PKG-CARTON")));
        assertEquals(0, new BigDecimal("238").compareTo(qtyByCode.get("FG-MRK-200G")));

        // STEP 4: Salesman A places order for Retailer A (Tamil Nadu): 150 packets
        String orderABody = String.format("""
                {
                  "customerId": %d,
                  "idempotencyKey": "benchmark-order-a",
                  "items": [{"productId": %d, "quantity": 150}]
                }
                """, retailerAId, murukkuId);
        JsonNode orderANode = objectMapper.readTree(mockMvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + salesmanAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderABody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.data.subtotal").value(7500.0))
                .andExpect(jsonPath("$.data.applicableGstType").value("CGST + SGST"))
                .andExpect(jsonPath("$.data.stockSufficient").value(true))
                .andReturn().getResponse().getContentAsString()).path("data");
        Long orderAId = orderANode.path("id").asLong();

        // STEP 5: Admin approves, creates GST invoice (CGST 187.50 + SGST 187.50 = 7875), and records dispatch
        mockMvc.perform(post("/api/orders/" + orderAId + "/approve")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"));

        JsonNode invoiceANode = objectMapper.readTree(mockMvc.perform(post("/api/invoices")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"salesOrderId\":" + orderAId + "}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.taxableTotal").value(7500.0))
                .andExpect(jsonPath("$.data.cgstTotal").value(187.5))
                .andExpect(jsonPath("$.data.sgstTotal").value(187.5))
                .andExpect(jsonPath("$.data.igstTotal").value(0.0))
                .andExpect(jsonPath("$.data.grandTotal").value(7875.0))
                .andReturn().getResponse().getContentAsString()).path("data");
        Long invoiceAId = invoiceANode.path("id").asLong();

        // Download Invoice PDF
        MvcResult pdfResult = mockMvc.perform(get("/api/invoices/" + invoiceAId + "/pdf")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn();
        assertTrue(pdfResult.getResponse().getContentAsByteArray().length > 500);

        // Dispatch Retailer A
        mockMvc.perform(post("/api/invoices/" + invoiceAId + "/dispatch")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"vehicleNumber\":\"TN45AB1234\"}"))
                .andExpect(status().isCreated());

        // Finished goods stock after dispatch must be 238 - 150 = 88 packets
        JsonNode postDispatchSummary = objectMapper.readTree(mockMvc.perform(get("/api/inventory/summary?itemType=FINISHED_GOOD")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).path("data");
        assertEquals(0, new BigDecimal("88").compareTo(new BigDecimal(postDispatchSummary.get(0).path("quantityOnHand").asText())));

        // STEP 6: Salesman B places order for Distributor B (Karnataka): 120 packets -> shortage of 32 flagged, IGST applies, dispatch blocked
        String orderBBody = String.format("""
                {
                  "customerId": %d,
                  "items": [{"productId": %d, "quantity": 120}]
                }
                """, distributorBId, murukkuId);
        JsonNode orderBNode = objectMapper.readTree(mockMvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + salesmanBToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderBBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.applicableGstType").value("IGST"))
                .andExpect(jsonPath("$.data.stockSufficient").value(false))
                .andExpect(jsonPath("$.data.stockChecks[0].shortageQty").value(32))
                .andReturn().getResponse().getContentAsString()).path("data");
        Long orderBId = orderBNode.path("id").asLong();

        // Strict approval without allowShortage fails with 409 and shortage=32
        mockMvc.perform(post("/api/orders/" + orderBId + "/approve")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.data.shortage").value(32));

        // Even if approved as backorder & invoiced (showing IGST), dispatch MUST be blocked with 32 shortage
        mockMvc.perform(post("/api/orders/" + orderBId + "/approve?allowShortage=true")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        JsonNode invoiceBNode = objectMapper.readTree(mockMvc.perform(post("/api/invoices")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"salesOrderId\":" + orderBId + "}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.interState").value(true))
                .andExpect(jsonPath("$.data.igstTotal").value(300.0))
                .andExpect(jsonPath("$.data.grandTotal").value(6300.0))
                .andReturn().getResponse().getContentAsString()).path("data");
        Long invoiceBId = invoiceBNode.path("id").asLong();

        mockMvc.perform(post("/api/invoices/" + invoiceBId + "/dispatch")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.data.shortage").value(32));

        // STEP 7: Record Rs 4,000 payment from Retailer A -> Outstanding Rs 3,875
        String paymentBody = String.format("""
                {
                  "customerId": %d,
                  "amount": 4000.00,
                  "paymentMode": "UPI",
                  "referenceNumber": "UPI-RET-A-001",
                  "allocations": [{"invoiceId": %d, "amount": 4000.00}]
                }
                """, retailerAId, invoiceAId);
        mockMvc.perform(post("/api/payments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(paymentBody))
                .andExpect(status().isCreated());

        // Over-allocation must be prevented
        String overAllocBody = String.format("""
                {
                  "customerId": %d,
                  "amount": 5000.00,
                  "paymentMode": "CASH",
                  "allocations": [{"invoiceId": %d, "amount": 5000.00}]
                }
                """, retailerAId, invoiceAId);
        mockMvc.perform(post("/api/payments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(overAllocBody))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/invoices/" + invoiceAId)
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outstandingAmount").value(3875.0));

        // STEP 8: Add Labour Rs 1,200 and Gas/Power Rs 600 -> Total Cost 5855 / 188 = 31.1436/pkt
        mockMvc.perform(post("/api/production-runs/" + runId + "/expenses")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expenseType\":\"LABOUR\",\"description\":\"Shift labour\",\"amount\":1200.00}"))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/production-runs/" + runId + "/expenses")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expenseType\":\"GAS_POWER\",\"description\":\"LPG & electricity\",\"amount\":600.00}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.costing.rawMaterialCost").value(3435.0))
                .andExpect(jsonPath("$.data.costing.packagingCost").value(620.0))
                .andExpect(jsonPath("$.data.costing.labourCost").value(1200.0))
                .andExpect(jsonPath("$.data.costing.gasPowerCost").value(600.0))
                .andExpect(jsonPath("$.data.costing.totalProductionCost").value(5855.0))
                .andExpect(jsonPath("$.data.costing.costPerPacket").value(31.1436));

        // STEP 9: Reports, Exports & Auditor read-only enforcement
        mockMvc.perform(get("/api/reports/dashboard")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.yieldVarianceAlertCount").value(1))
                .andExpect(jsonPath("$.data.consumptionVarianceAlertCount").value(1));

        for (String key : new String[]{"SALES_REGISTER", "GST_SUMMARY", "PURCHASE_REGISTER", "STOCK_LEDGER", "COST_PER_PACKET", "RECEIVABLES_AGEING"}) {
            mockMvc.perform(get("/api/reports/" + key)
                            .header("Authorization", "Bearer " + auditorToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.reportKey").value(key));
        }

        byte[] csvBytes = mockMvc.perform(get("/api/reports/SALES_REGISTER/export?format=csv")
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        assertTrue(csvBytes.length > 50);

        byte[] xlsxBytes = mockMvc.perform(get("/api/reports/COST_PER_PACKET/export?format=xlsx")
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        assertTrue(xlsxBytes.length > 1000);

        byte[] rptPdfBytes = mockMvc.perform(get("/api/reports/GST_SUMMARY/export?format=pdf")
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        assertTrue(rptPdfBytes.length > 500);

        // Auditor is strictly read-only
        mockMvc.perform(post("/api/purchases")
                        .header("Authorization", "Bearer " + auditorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(purchaseBody))
                .andExpect(status().isForbidden());
    }
}
