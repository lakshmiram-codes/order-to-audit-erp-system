package com.factory.orderaudit;

import com.factory.orderaudit.audit.AuditLogRepository;
import com.factory.orderaudit.customer.CustomerRepository;
import com.factory.orderaudit.invoice.CreditNote;
import com.factory.orderaudit.invoice.CreditNoteRepository;
import com.factory.orderaudit.invoice.Invoice;
import com.factory.orderaudit.invoice.InvoiceRepository;
import com.factory.orderaudit.invoice.InvoiceStatus;
import com.factory.orderaudit.payment.Payment;
import com.factory.orderaudit.payment.PaymentAllocation;
import com.factory.orderaudit.payment.PaymentRepository;
import com.factory.orderaudit.payment.PaymentStatus;
import com.factory.orderaudit.product.ProductRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class Phase9AuditCorrectionsIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private InvoiceRepository invoiceRepository;

    @Autowired
    private CreditNoteRepository creditNoteRepository;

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

    private long createCustomer(String adminToken, String code, String name, String state, String stateCode, String gstin, String paymentTerms) throws Exception {
        Map<String, Object> body = new java.util.HashMap<>();
        body.put("code", code);
        body.put("name", name);
        body.put("customerType", "WHOLESALER");
        if (gstin != null) body.put("gstin", gstin);
        body.put("state", state);
        body.put("stateCode", stateCode);
        body.put("paymentTerms", paymentTerms);
        String resp = mockMvc.perform(post("/api/customers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(resp).path("data").path("id").asLong();
    }

    private JsonNode createProductWithOpeningFg(String adminToken, String sku, String name, double price, double gstRate, double fgQty) throws Exception {
        String payload = objectMapper.writeValueAsString(Map.ofEntries(
                Map.entry("sku", sku),
                Map.entry("name", name),
                Map.entry("category", "Traditional Snacks"),
                Map.entry("productType", "FINISHED_GOOD"),
                Map.entry("hsnCode", "19059090"),
                Map.entry("gstRate", gstRate),
                Map.entry("baseSellingPrice", price),
                Map.entry("unitCode", "packet"),
                Map.entry("packWeightGrams", 200),
                Map.entry("packetsPerCarton", 20),
                Map.entry("reorderLevel", 5)
        ));
        JsonNode prod = objectMapper.readTree(mockMvc.perform(post("/api/products")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).path("data");

        if (fgQty > 0) {
            JsonNode fgSummary = objectMapper.readTree(mockMvc.perform(get("/api/inventory/summary")
                            .param("itemType", "FINISHED_GOOD")
                            .param("search", name)
                            .header("Authorization", "Bearer " + adminToken))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString()).path("data");
            long fgItemId = fgSummary.get(0).path("inventoryItemId").asLong();
            mockMvc.perform(post("/api/inventory/opening-stock")
                            .header("Authorization", "Bearer " + adminToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(Map.of(
                                    "inventoryItemId", fgItemId, "quantity", fgQty, "unitCode", "packet", "unitCost", 30
                            ))))
                    .andExpect(status().isCreated());
        }
        return prod;
    }

    private JsonNode createAndApproveAndInvoice(String adminToken, long customerId, long productId, double qty,
                                                LocalDate orderDate, LocalDate invoiceDate, LocalDate dueDate) throws Exception {
        String orderResp = mockMvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "customerId", customerId,
                                "orderDate", orderDate.toString(),
                                "items", List.of(Map.of("productId", productId, "quantity", qty, "unitCode", "packet"))
                        ))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long orderId = objectMapper.readTree(orderResp).path("data").path("id").asLong();

        mockMvc.perform(post("/api/orders/" + orderId + "/approve?allowShortage=true")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        Map<String, Object> invReq = new java.util.HashMap<>();
        invReq.put("salesOrderId", orderId);
        invReq.put("invoiceDate", invoiceDate.toString());
        if (dueDate != null) {
            invReq.put("dueDate", dueDate.toString());
        }
        String invResp = mockMvc.perform(post("/api/invoices")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invReq)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(invResp).path("data");
    }

    @Test
    void paymentReversalAndDueDateReceivablesAgeingWithAdvancesAndCreditNotes() throws Exception {
        String adminToken = login("admin");
        String auditorToken = login("auditor");
        String ownerToken = login("owner");
        String salesmanToken = login("salesman_a");
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();

        long custId = createCustomer(adminToken, "CUST-AGE-" + suffix, "Ageing Mart " + suffix,
                "Tamil Nadu", "33", "33AABCU9603R1ZM", "Net 15");
        JsonNode prod = createProductWithOpeningFg(adminToken, "MRK-AGE-" + suffix, "Ageing Murukku " + suffix,
                100.00, 5.0, 500);
        long prodId = prod.path("id").asLong();

        LocalDate refDate = LocalDate.of(2029, 7, 15);
        // 10 packets @ 100 + 5% = 1050.00 each
        JsonNode invCurrent = createAndApproveAndInvoice(adminToken, custId, prodId, 10,
                LocalDate.of(2029, 7, 10), LocalDate.of(2029, 7, 10), null); // payment_terms=Net 15 -> due 2029-07-25 (Current)
        assertEquals("2029-07-25", invCurrent.path("dueDate").asText());

        JsonNode inv1To30 = createAndApproveAndInvoice(adminToken, custId, prodId, 10,
                LocalDate.of(2029, 6, 15), LocalDate.of(2029, 6, 15), LocalDate.of(2029, 6, 30)); // 15 days overdue on 2029-07-15
        JsonNode inv31To60 = createAndApproveAndInvoice(adminToken, custId, prodId, 10,
                LocalDate.of(2029, 5, 1), LocalDate.of(2029, 5, 1), LocalDate.of(2029, 5, 31)); // 45 days overdue
        JsonNode inv61To90 = createAndApproveAndInvoice(adminToken, custId, prodId, 10,
                LocalDate.of(2029, 4, 15), LocalDate.of(2029, 4, 15), LocalDate.of(2029, 5, 1)); // 75 days overdue
        JsonNode inv90Plus = createAndApproveAndInvoice(adminToken, custId, prodId, 10,
                LocalDate.of(2029, 3, 1), LocalDate.of(2029, 3, 1), LocalDate.of(2029, 4, 1)); // 105 days overdue
        JsonNode invFullyPaid = createAndApproveAndInvoice(adminToken, custId, prodId, 10,
                LocalDate.of(2029, 6, 1), LocalDate.of(2029, 6, 1), LocalDate.of(2029, 6, 10));

        long invCurId = invCurrent.path("id").asLong();
        long inv1Id = inv1To30.path("id").asLong();
        long inv31Id = inv31To60.path("id").asLong();
        long inv61Id = inv61To90.path("id").asLong();
        long inv90Id = inv90Plus.path("id").asLong();
        long invPaidId = invFullyPaid.path("id").asLong();

        // Full payment on invFullyPaid
        mockMvc.perform(post("/api/payments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "customerId", custId,
                                "paymentDate", "2029-06-05",
                                "amount", 1050.00,
                                "paymentMode", "NEFT",
                                "referenceNumber", "NEFT-FULL-" + suffix,
                                "allocations", List.of(Map.of("invoiceId", invPaidId, "amount", 1050.00))
                        ))))
                .andExpect(status().isCreated());

        // Multi-invoice payment: 400 on inv1Id + 500 on inv31Id = 900 total (then reverse it!)
        String revPayResp = mockMvc.perform(post("/api/payments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "customerId", custId,
                                "paymentDate", "2029-07-12",
                                "amount", 900.00,
                                "paymentMode", "CHEQUE",
                                "referenceNumber", "CHQ-" + suffix,
                                "allocations", List.of(
                                        Map.of("invoiceId", inv1Id, "amount", 400.00),
                                        Map.of("invoiceId", inv31Id, "amount", 500.00)
                                )
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("RECORDED"))
                .andReturn().getResponse().getContentAsString();
        long revPayId = objectMapper.readTree(revPayResp).path("data").path("id").asLong();

        // Confirm invoices are PARTIALLY_PAID prior to reversal
        assertEquals(InvoiceStatus.PARTIALLY_PAID, invoiceRepository.findById(inv1Id).orElseThrow().getStatus());
        assertEquals(InvoiceStatus.PARTIALLY_PAID, invoiceRepository.findById(inv31Id).orElseThrow().getStatus());

        // Non-ADMIN cannot reverse payment (403)
        mockMvc.perform(post("/api/payments/" + revPayId + "/reverse")
                        .header("Authorization", "Bearer " + auditorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Cheque bounced\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/payments/" + revPayId + "/reverse")
                        .header("Authorization", "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Cheque bounced\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/payments/" + revPayId + "/reverse")
                        .header("Authorization", "Bearer " + salesmanToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Cheque bounced\"}"))
                .andExpect(status().isForbidden());

        // Reverse payment as ADMIN
        mockMvc.perform(post("/api/payments/" + revPayId + "/reverse")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Cheque dishonoured by clearing bank\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REVERSED"))
                .andExpect(jsonPath("$.data.reversalReason").value("Cheque dishonoured by clearing bank"))
                .andExpect(jsonPath("$.data.reversedByUsername").value("admin"))
                .andExpect(jsonPath("$.data.allocations[0].reversed").value(true));

        // Duplicate reversal blocked
        mockMvc.perform(post("/api/payments/" + revPayId + "/reverse")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Duplicate retry\"}"))
                .andExpect(status().isBadRequest());

        // Verify payment & allocation history preserved in DB, invoices recalculated to POSTED with full due
        Payment persistedReversed = paymentRepository.findById(revPayId).orElseThrow();
        assertEquals(PaymentStatus.REVERSED, persistedReversed.getStatus());
        Invoice reloadedInv1 = invoiceRepository.findById(inv1Id).orElseThrow();
        assertEquals(0, BigDecimal.ZERO.compareTo(reloadedInv1.getAllocatedAmount()));
        assertEquals(InvoiceStatus.POSTED, reloadedInv1.getStatus());
        Invoice reloadedInv31 = invoiceRepository.findById(inv31Id).orElseThrow();
        assertEquals(0, BigDecimal.ZERO.compareTo(reloadedInv31.getAllocatedAmount()));
        assertEquals(InvoiceStatus.POSTED, reloadedInv31.getStatus());
        assertTrue(auditLogRepository.findAllByOrderByCreatedAtDescIdDesc(PageRequest.of(0, 30)).stream()
                .anyMatch(a -> "PAYMENT_REVERSED".equals(a.getAction()) && revPayId == a.getEntityId()));

        // Partial payment on 1-30 invoice (250) + partial credit note on 31-60 invoice (350) + unallocated advance (600)
        mockMvc.perform(post("/api/payments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "customerId", custId,
                                "paymentDate", "2029-07-10",
                                "amount", 250.00,
                                "paymentMode", "UPI",
                                "allocations", List.of(Map.of("invoiceId", inv1Id, "amount", 250.00))
                        ))))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/invoices/" + inv31Id + "/credit-note")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":350.00,\"reason\":\"Rate adjustment\",\"creditDate\":\"2029-07-11\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/payments")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "customerId", custId,
                                "paymentDate", "2029-07-14",
                                "amount", 600.00,
                                "paymentMode", "NEFT",
                                "notes", "On-account advance",
                                "allocations", List.of()
                        ))))
                .andExpect(status().isCreated());

        // Check customer-wise ageing asOfDate = 2029-07-15
        JsonNode custAgeingResp = objectMapper.readTree(mockMvc.perform(get("/api/payments/receivables")
                        .param("asOfDate", refDate.toString())
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).path("data");

        JsonNode targetCust = null;
        for (JsonNode n : custAgeingResp) {
            if (n.path("customerId").asLong() == custId) targetCust = n;
        }
        assertNotNull(targetCust);
        assertEquals(6300.00, targetCust.path("totalInvoiced").asDouble(), 0.01);
        assertEquals(1300.00, targetCust.path("totalPaid").asDouble(), 0.01); // 1050 + 250 allocated
        assertEquals(1900.00, targetCust.path("totalReceipts").asDouble(), 0.01); // 1050 + 250 + 600 unallocated
        assertEquals(600.00, targetCust.path("unallocatedAdvance").asDouble(), 0.01);
        assertEquals(350.00, targetCust.path("totalCreditNotes").asDouble(), 0.01);
        assertEquals(4650.00, targetCust.path("outstandingBalance").asDouble(), 0.01); // 1050 + 800 + 700 + 1050 + 1050
        assertEquals(4050.00, targetCust.path("netReceivable").asDouble(), 0.01); // 4650 - 600
        assertEquals(1050.00, targetCust.path("currentNotDue").asDouble(), 0.01);
        assertEquals(800.00, targetCust.path("days1To30").asDouble(), 0.01);
        assertEquals(700.00, targetCust.path("days31To60").asDouble(), 0.01);
        assertEquals(1050.00, targetCust.path("days61To90").asDouble(), 0.01);
        assertEquals(1050.00, targetCust.path("days90Plus").asDouble(), 0.01);
        assertEquals(3600.00, targetCust.path("overdueBalance").asDouble(), 0.01);

        // Check invoice-wise ageing
        JsonNode invAgeingResp = objectMapper.readTree(mockMvc.perform(get("/api/payments/receivables/invoices")
                        .param("asOfDate", refDate.toString())
                        .param("customerId", String.valueOf(custId))
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).path("data");
        assertEquals(6, invAgeingResp.size());
        for (JsonNode row : invAgeingResp) {
            long id = row.path("invoiceId").asLong();
            if (id == invPaidId) {
                assertEquals("SETTLED", row.path("ageingBucket").asText());
                assertEquals(0.0, row.path("outstandingAmount").asDouble(), 0.01);
            } else if (id == invCurId) {
                assertEquals("CURRENT", row.path("ageingBucket").asText());
            } else if (id == inv1Id) {
                assertEquals("1_30", row.path("ageingBucket").asText());
                assertEquals(15, row.path("overdueDays").asLong());
                assertEquals(800.0, row.path("outstandingAmount").asDouble(), 0.01);
            } else if (id == inv31Id) {
                assertEquals("31_60", row.path("ageingBucket").asText());
                assertEquals(700.0, row.path("outstandingAmount").asDouble(), 0.01);
            } else if (id == inv61Id) {
                assertEquals("61_90", row.path("ageingBucket").asText());
            } else if (id == inv90Id) {
                assertEquals("90_PLUS", row.path("ageingBucket").asText());
            }
        }
    }

    @Test
    void gstCreditNoteTaxComponentReconciliationReportsAndFilters() throws Exception {
        String adminToken = login("admin");
        String auditorToken = login("auditor");
        String ownerToken = login("owner");
        String salesmanToken = login("salesman_a");
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();

        // Intra-state registered customer (Tamil Nadu 33) + Inter-state registered customer (Karnataka 29)
        long tnCustId = createCustomer(adminToken, "CUST-TN-" + suffix, "Madras Stores " + suffix,
                "Tamil Nadu", "33", "33AAACM1234F1Z5", "Net 30");
        long kaCustId = createCustomer(adminToken, "CUST-KA-" + suffix, "Bengaluru Mart " + suffix,
                "Karnataka", "29", "29AAACB1234F1Z2", "Net 30");

        JsonNode prod = createProductWithOpeningFg(adminToken, "MRK-GST-" + suffix, "GST Spice Pack " + suffix,
                100.00, 5.0, 400);
        long prodId = prod.path("id").asLong();

        LocalDate testDate = LocalDate.of(2029, 11, 10);
        // Intra-state: 20 * 100 = 2000 taxable, CGST 50, SGST 50, Total 2100.00
        JsonNode tnInv = createAndApproveAndInvoice(adminToken, tnCustId, prodId, 20, testDate, testDate, null);
        long tnInvId = tnInv.path("id").asLong();

        // Inter-state: 10 * 100 = 1000 taxable, IGST 50, Total 1050.00
        JsonNode kaInv = createAndApproveAndInvoice(adminToken, kaCustId, prodId, 10, testDate, testDate, null);
        long kaInvId = kaInv.path("id").asLong();

        // Dispatch TN invoice first, then issue partial (1050.00 = half) and remaining credit notes
        mockMvc.perform(post("/api/invoices/" + tnInvId + "/dispatch")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dispatchDate\":\"2029-11-11\"}"))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/invoices/" + tnInvId + "/credit-note")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":1050.00,\"reason\":\"Half commercial discount\",\"creditDate\":\"2029-11-12\"}"))
                .andExpect(status().isOk());

        // Inter-state partial CN: 420.00 out of 1050.00 (40% -> taxable 400.00, IGST 20.00)
        mockMvc.perform(post("/api/invoices/" + kaInvId + "/credit-note")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":420.00,\"reason\":\"Damaged outer carton claim\",\"creditDate\":\"2029-11-12\"}"))
                .andExpect(status().isOk());

        List<CreditNote> tnNotes = creditNoteRepository.findByInvoiceIdOrderByCreditDateDescIdDesc(tnInvId);
        assertEquals(1, tnNotes.size());
        CreditNote tnCn = tnNotes.getFirst();
        assertEquals(0, new BigDecimal("1000.00").compareTo(tnCn.getTaxableAmount()));
        assertEquals(0, new BigDecimal("25.00").compareTo(tnCn.getCgstAmount()));
        assertEquals(0, new BigDecimal("25.00").compareTo(tnCn.getSgstAmount()));
        assertEquals(0, BigDecimal.ZERO.compareTo(tnCn.getIgstAmount()));

        List<CreditNote> kaNotes = creditNoteRepository.findByInvoiceIdOrderByCreditDateDescIdDesc(kaInvId);
        CreditNote kaCn = kaNotes.getFirst();
        assertEquals(0, new BigDecimal("400.00").compareTo(kaCn.getTaxableAmount()));
        assertEquals(0, new BigDecimal("20.00").compareTo(kaCn.getIgstAmount()));

        // Original invoice snapshots remain unchanged
        Invoice reloadedTn = invoiceRepository.findById(tnInvId).orElseThrow();
        assertEquals(0, new BigDecimal("2100.00").compareTo(reloadedTn.getGrandTotal()));

        // GST_SUMMARY filtered to month=2029-11&productId=<prodId> reconciles Original - CN = Net
        JsonNode gstSummary = objectMapper.readTree(mockMvc.perform(get("/api/reports/GST_SUMMARY")
                        .param("month", "2029-11")
                        .param("productId", String.valueOf(prodId))
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).path("data");
        assertEquals(3000.00, gstSummary.path("totals").path("origTaxable").asDouble(), 0.01);
        assertEquals(1400.00, gstSummary.path("totals").path("creditNoteTaxable").asDouble(), 0.01);
        assertEquals(1600.00, gstSummary.path("totals").path("netTaxable").asDouble(), 0.01);
        assertEquals(25.00, gstSummary.path("totals").path("netCgst").asDouble(), 0.01);
        assertEquals(25.00, gstSummary.path("totals").path("netSgst").asDouble(), 0.01);
        assertEquals(30.00, gstSummary.path("totals").path("netIgst").asDouble(), 0.01);
        assertEquals(1680.00, gstSummary.path("totals").path("netTotal").asDouble(), 0.01);

        // SALES_REGISTER includes Customer GSTIN & filters by customerId + financialYear + reconciles net totals
        JsonNode salesReg = objectMapper.readTree(mockMvc.perform(get("/api/reports/SALES_REGISTER")
                        .param("customerId", String.valueOf(tnCustId))
                        .param("financialYear", "2029-30")
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).path("data");
        assertEquals(1, salesReg.path("rows").size());
        assertTrue(salesReg.path("columns").toString().contains("Customer GSTIN"));
        assertTrue(salesReg.path("rows").get(0).toString().contains("33AAACM1234F1Z5"));
        assertEquals(1050.00, salesReg.path("totals").path("grandTotal").asDouble(), 0.01);

        // Stock Summary reports explicitly label Closing Balance snapshot
        mockMvc.perform(get("/api/reports/RAW_STOCK_SUMMARY")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title", containsString("Closing Stock Balances")))
                .andExpect(jsonPath("$.data.totals.snapshotType").value("CLOSING_BALANCE_LIVE"));

        // Filtered CSV, XLSX, PDF exports work cleanly
        byte[] csv = mockMvc.perform(get("/api/reports/GST_SUMMARY/export?format=csv&month=2029-11")
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertTrue(csv.length > 40);
        byte[] xlsx = mockMvc.perform(get("/api/reports/SALES_REGISTER/export?format=xlsx&financialYear=2029-30")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertTrue(xlsx.length > 1000);
        byte[] pdf = mockMvc.perform(get("/api/reports/GST_SUMMARY/export?format=pdf&month=2029-11")
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertTrue(pdf.length > 500);

        // Complete Owner Dashboard metrics & charts + SALESMAN restriction
        mockMvc.perform(get("/api/reports/dashboard")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.monthlySales").isNumber())
                .andExpect(jsonPath("$.data.monthlyPurchases").isNumber())
                .andExpect(jsonPath("$.data.monthlyCollections").isNumber())
                .andExpect(jsonPath("$.data.grossMargin").isNumber())
                .andExpect(jsonPath("$.data.overdueReceivables").isNumber())
                .andExpect(jsonPath("$.data.monthlySalesTrend").isArray())
                .andExpect(jsonPath("$.data.salesVsPurchases").isArray())
                .andExpect(jsonPath("$.data.productWiseSales").isArray())
                .andExpect(jsonPath("$.data.receivablesAgeing.length()").value(5))
                .andExpect(jsonPath("$.data.plannedVsActualProduction").isArray())
                .andExpect(jsonPath("$.data.productionCostBreakdown.length()").value(5));

        mockMvc.perform(get("/api/reports/dashboard")
                        .header("Authorization", "Bearer " + salesmanToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void costingFinalizationVarianceZeroOutputSafetyAndPhase7Completion() throws Exception {
        String adminToken = login("admin");
        String supervisorToken = login("supervisor");
        String auditorToken = login("auditor");
        String ownerToken = login("owner");
        String suffix = UUID.randomUUID().toString().substring(0, 6).toUpperCase();

        JsonNode prod = createProductWithOpeningFg(adminToken, "MRK-CST-" + suffix, "Costing Snack " + suffix,
                60.00, 5.0, 0);
        long prodId = prod.path("id").asLong();
        long packId = prod.path("packSizes").get(0).path("id").asLong();

        // Create raw & packaging material with opening stock
        String rmResp = mockMvc.perform(post("/api/inventory/items")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "code", "RM-CST-" + suffix, "name", "Gram Flour " + suffix,
                                "itemType", "RAW_MATERIAL", "unitCode", "kg", "reorderLevel", 5
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long rmId = objectMapper.readTree(rmResp).path("data").path("id").asLong();
        mockMvc.perform(post("/api/inventory/opening-stock")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "inventoryItemId", rmId, "quantity", 200, "unitCode", "kg", "unitCost", 50
                        ))))
                .andExpect(status().isCreated());

        // BOM: 10 kg for 100 packets (Planned material cost = 10 * 50 = Rs 500.00)
        String bomResp = mockMvc.perform(post("/api/boms")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "bomCode", "BOM-CST-" + suffix,
                                "productId", prodId,
                                "packSizeId", packId,
                                "expectedOutputQty", 100,
                                "outputUnitCode", "packet",
                                "activateImmediately", true,
                                "items", List.of(Map.of("inventoryItemId", rmId, "standardQty", 10, "unitCode", "kg", "packagingRule", "BOM_PROPORTIONAL"))
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long bomId = objectMapper.readTree(bomResp).path("data").path("id").asLong();

        // Run 1: Normal Phase 7 lifecycle -> COMPLETED auto-generates PROVISIONAL CostingRecord with variance
        String runResp = mockMvc.perform(post("/api/production")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "productId", prodId, "packSizeId", packId, "bomId", bomId,
                                "plannedOutputQty", 100, "initialStatus", "PLANNED"
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long runId = objectMapper.readTree(runResp).path("data").path("id").asLong();

        mockMvc.perform(post("/api/production/" + runId + "/start")
                        .header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/production/" + runId + "/materials/actual")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "items", List.of(Map.of(
                                        "inventoryItemId", rmId, "actualConsumedQty", 12,
                                        "wastageQty", 0, "returnedQty", 0, "unitCode", "kg"
                                ))
                        ))))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/production/" + runId + "/output")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "goodOutputQty", 100, "rejectedOutputQty", 0, "unitCode", "packet"
                        ))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/production/" + runId + "/complete")
                        .header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.costing.status").value("PROVISIONAL"))
                .andExpect(jsonPath("$.data.costing.rawMaterialCost").value(600.0))
                .andExpect(jsonPath("$.data.costing.plannedProductionCost").value(500.0))
                .andExpect(jsonPath("$.data.costing.costVarianceAmount").value(100.0))
                .andExpect(jsonPath("$.data.costing.costVariancePct").value(20.0));

        // Add overhead while PROVISIONAL -> recalculates automatically
        mockMvc.perform(post("/api/production-runs/" + runId + "/expenses")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expenseType\":\"LABOUR\",\"description\":\"Batch labour\",\"amount\":200.00}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.costing.totalProductionCost").value(800.0))
                .andExpect(jsonPath("$.data.costing.costVarianceAmount").value(300.0))
                .andExpect(jsonPath("$.data.costing.costPerPacket").value(8.0));

        // Explicit recalculate works before finalization
        mockMvc.perform(post("/api/costing/run/" + runId + "/recalculate")
                        .header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PROVISIONAL"));

        // Auditor & Owner blocked from finalizing
        mockMvc.perform(post("/api/costing/run/" + runId + "/finalize")
                        .header("Authorization", "Bearer " + auditorToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/costing/run/" + runId + "/finalize")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isForbidden());

        // Finalize costing
        JsonNode finalized = objectMapper.readTree(mockMvc.perform(post("/api/costing/run/" + runId + "/finalize")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("FINALIZED"))
                .andExpect(jsonPath("$.data.finalizedByUsername").value("admin"))
                .andReturn().getResponse().getContentAsString()).path("data");
        long costingId = finalized.path("id").asLong();

        assertTrue(auditLogRepository.findAllByOrderByCreatedAtDescIdDesc(PageRequest.of(0, 30)).stream()
                .anyMatch(a -> "COST_FINALIZED".equals(a.getAction()) && costingId == a.getEntityId()));

        // Historical snapshot lock: recalculate, duplicate finalize, and late expenses MUST be blocked
        mockMvc.perform(post("/api/costing/run/" + runId + "/recalculate")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/costing/run/" + runId + "/finalize")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/production-runs/" + runId + "/expenses")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expenseType\":\"GAS_POWER\",\"description\":\"Late bill\",\"amount\":100.00}"))
                .andExpect(status().isBadRequest());

        // Run 2: Zero good output run must NOT divide by zero
        String zeroRunResp = mockMvc.perform(post("/api/production")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "productId", prodId, "packSizeId", packId, "bomId", bomId,
                                "plannedOutputQty", 100, "initialStatus", "PLANNED"
                        ))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long zeroRunId = objectMapper.readTree(zeroRunResp).path("data").path("id").asLong();

        mockMvc.perform(post("/api/production/" + zeroRunId + "/start")
                        .header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/production/" + zeroRunId + "/materials/actual")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "items", List.of(Map.of(
                                        "inventoryItemId", rmId, "actualConsumedQty", 10,
                                        "wastageQty", 0, "returnedQty", 0, "unitCode", "kg"
                                ))
                        ))))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/production/" + zeroRunId + "/output")
                        .header("Authorization", "Bearer " + supervisorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "goodOutputQty", 0, "rejectedOutputQty", 100, "unitCode", "packet"
                        ))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/production/" + zeroRunId + "/complete")
                        .header("Authorization", "Bearer " + supervisorToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.costing.goodOutputQty").value(0))
                .andExpect(jsonPath("$.data.costing.costPerPacket").value(0))
                .andExpect(jsonPath("$.data.costing.totalProductionCost").value(500.0));
    }
}
