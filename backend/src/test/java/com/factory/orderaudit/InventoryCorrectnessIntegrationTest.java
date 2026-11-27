package com.factory.orderaudit;

import com.factory.orderaudit.exception.BusinessException;
import com.factory.orderaudit.exception.InsufficientStockException;
import com.factory.orderaudit.inventory.*;
import com.factory.orderaudit.user.User;
import com.factory.orderaudit.user.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class InventoryCorrectnessIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private InventoryService inventoryService;

    @Autowired
    private StockBalanceRepository stockBalanceRepository;

    @Autowired
    private StockLedgerRepository stockLedgerRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private void runAsAdmin(Runnable action) {
        SecurityContext ctx = SecurityContextHolder.createEmptyContext();
        ctx.setAuthentication(new UsernamePasswordAuthenticationToken(
                "admin", null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
        SecurityContextHolder.setContext(ctx);
        try {
            action.run();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void weightedAverageValueRemainsExactAcrossReceiptsAndConsumptions() {
        User admin = userRepository.findByUsername("admin").orElseThrow();
        String code = "TEST-WAVG-" + UUID.randomUUID().toString().substring(0, 6);
        InventoryItem item = inventoryService.createInventoryItem(new InventoryDtos.CreateInventoryItemRequest(
                code, "Weighted Avg Test Flour", InventoryItemType.RAW_MATERIAL, "kg", BigDecimal.TEN
        ));

        // 100 kg @ 42.00 = 4200.00; + 60 kg @ 45.00 = 2700.00 => 160 kg, 6900.00, avg 43.1250
        inventoryService.recordReceipt(item.getId(), new BigDecimal("100"), "kg", new BigDecimal("42.00"),
                StockTransactionType.OPENING, "TEST", item.getId(), "T-OPEN", LocalDate.now(), admin, "open");
        inventoryService.recordReceipt(item.getId(), new BigDecimal("60"), "kg", new BigDecimal("45.00"),
                StockTransactionType.PURCHASE_RECEIPT, "TEST", item.getId(), "T-PO", LocalDate.now(), admin, "po");

        // Consume 33 kg @ 43.1250 = 1423.125 -> rounded 1423.13
        var consumed = inventoryService.consumeStock(item.getId(), new BigDecimal("33"), "kg",
                StockTransactionType.PRODUCTION_ISSUE, "TEST", item.getId(), "T-ISS", LocalDate.now(), admin, "issue");
        assertEquals(0, new BigDecimal("1423.13").compareTo(consumed.totalCost()));

        StockBalance sb = stockBalanceRepository.findById(item.getId()).orElseThrow();
        // Remaining value MUST equal oldValue (6900.00) - actual rounded consumption cost (1423.13) = 5476.87
        assertEquals(0, new BigDecimal("127.0000").compareTo(sb.getQuantityOnHand()));
        assertEquals(0, new BigDecimal("5476.87").compareTo(sb.getTotalValue()));

        // Reconciliation report must show zero discrepancy against stock_ledger
        var row = inventoryService.reconcileStock().stream()
                .filter(r -> r.inventoryItemId().equals(item.getId()))
                .findFirst().orElseThrow();
        assertTrue(row.reconciled(), "Balance and ledger value must reconcile with zero drift");
        assertEquals(0, BigDecimal.ZERO.compareTo(row.qtyDiscrepancy()));
        assertEquals(0, BigDecimal.ZERO.compareTo(row.valueDiscrepancy()));
    }

    @Test
    void increaseAdjustmentsConvertGramsAndMillilitresBeforeValuing() {
        User admin = userRepository.findByUsername("admin").orElseThrow();
        String kgCode = "TEST-ADJ-KG-" + UUID.randomUUID().toString().substring(0, 6);
        InventoryItem flour = inventoryService.createInventoryItem(new InventoryDtos.CreateInventoryItemRequest(
                kgCode, "Test Flour", InventoryItemType.RAW_MATERIAL, "kg", BigDecimal.ONE
        ));
        inventoryService.recordReceipt(flour.getId(), new BigDecimal("10"), "kg", new BigDecimal("42.00"),
                StockTransactionType.OPENING, "TEST", flour.getId(), "T-KG", LocalDate.now(), admin, "open");

        String lCode = "TEST-ADJ-L-" + UUID.randomUUID().toString().substring(0, 6);
        InventoryItem oil = inventoryService.createInventoryItem(new InventoryDtos.CreateInventoryItemRequest(
                lCode, "Test Oil", InventoryItemType.RAW_MATERIAL, "litre", BigDecimal.ONE
        ));
        inventoryService.recordReceipt(oil.getId(), new BigDecimal("10"), "litre", new BigDecimal("140.00"),
                StockTransactionType.OPENING, "TEST", oil.getId(), "T-L", LocalDate.now(), admin, "open");

        runAsAdmin(() -> {
            // +500 g on 42/kg item => +0.5 kg = +21.00 (total 10.5 kg, value 441.00)
            inventoryService.recordAdjustment(new InventoryDtos.CreateAdjustmentRequest(
                    flour.getId(), "INCREASE", new BigDecimal("500"), "g", "Scale recount", LocalDate.now()
            ));
            // +500 ml on 140/litre item => +0.5 litre = +70.00 (total 10.5 litre, value 1470.00)
            inventoryService.recordAdjustment(new InventoryDtos.CreateAdjustmentRequest(
                    oil.getId(), "INCREASE", new BigDecimal("500"), "ml", "Drum top-up recount", LocalDate.now()
            ));
        });

        StockBalance flourBal = stockBalanceRepository.findById(flour.getId()).orElseThrow();
        assertEquals(0, new BigDecimal("10.5000").compareTo(flourBal.getQuantityOnHand()));
        assertEquals(0, new BigDecimal("441.00").compareTo(flourBal.getTotalValue()));
        assertEquals(0, new BigDecimal("42.0000").compareTo(flourBal.getAvgUnitCost()));

        StockBalance oilBal = stockBalanceRepository.findById(oil.getId()).orElseThrow();
        assertEquals(0, new BigDecimal("10.5000").compareTo(oilBal.getQuantityOnHand()));
        assertEquals(0, new BigDecimal("1470.00").compareTo(oilBal.getTotalValue()));
        assertEquals(0, new BigDecimal("140.0000").compareTo(oilBal.getAvgUnitCost()));
    }

    @Test
    void detectsDiscrepancyInReconciliationAndEnforcesLedgerImmutabilityAtDbLevel() {
        User admin = userRepository.findByUsername("admin").orElseThrow();
        String code = "TEST-IMM-" + UUID.randomUUID().toString().substring(0, 6);
        InventoryItem item = inventoryService.createInventoryItem(new InventoryDtos.CreateInventoryItemRequest(
                code, "Immutability Test Item", InventoryItemType.RAW_MATERIAL, "kg", BigDecimal.ONE
        ));
        inventoryService.recordReceipt(item.getId(), new BigDecimal("10"), "kg", new BigDecimal("50.00"),
                StockTransactionType.OPENING, "TEST", item.getId(), "T-IMM", LocalDate.now(), admin, "open");

        Long ledgerId = stockLedgerRepository.findByInventoryItemIdOrderByTransactionDateAscIdAsc(item.getId())
                .getFirst().getId();

        // Direct SQL UPDATE and DELETE on stock_ledger must be rejected by trg_stock_ledger_immutable
        assertThrows(Exception.class, () -> transactionTemplate.executeWithoutResult(status -> {
            entityManager.createNativeQuery("UPDATE stock_ledger SET quantity_delta = 999 WHERE id = :id")
                    .setParameter("id", ledgerId)
                    .executeUpdate();
        }));

        assertThrows(Exception.class, () -> transactionTemplate.executeWithoutResult(status -> {
            entityManager.createNativeQuery("DELETE FROM stock_ledger WHERE id = :id")
                    .setParameter("id", ledgerId)
                    .executeUpdate();
        }));

        // Simulate external balance corruption and verify reconciliation detects & audits correction
        transactionTemplate.executeWithoutResult(status -> {
            entityManager.createNativeQuery("UPDATE stock_balances SET quantity_on_hand = 12.0000 WHERE inventory_item_id = :id")
                    .setParameter("id", item.getId())
                    .executeUpdate();
        });

        var discrepancy = inventoryService.reconcileStock().stream()
                .filter(r -> r.inventoryItemId().equals(item.getId()))
                .findFirst().orElseThrow();
        assertFalse(discrepancy.reconciled());
        assertEquals(0, new BigDecimal("2.0000").compareTo(discrepancy.qtyDiscrepancy()));

        runAsAdmin(() -> inventoryService.reconcileItem(item.getId(), "Physical recount correction"));

        var reconciled = inventoryService.reconcileStock().stream()
                .filter(r -> r.inventoryItemId().equals(item.getId()))
                .findFirst().orElseThrow();
        assertTrue(reconciled.reconciled());
    }

    @Test
    void openingStockDuplicateRejectedAndAdjustmentsValidateReasonNegativeStockAndInactiveItems() {
        String code = "TEST-OPEN-" + UUID.randomUUID().toString().substring(0, 6);
        InventoryItem item = inventoryService.createInventoryItem(new InventoryDtos.CreateInventoryItemRequest(
                code, "Opening & Adj Test Spice", InventoryItemType.RAW_MATERIAL, "kg", new BigDecimal("5.00")
        ));

        runAsAdmin(() -> {
            var opened = inventoryService.recordOpeningStock(new InventoryDtos.OpeningStockRequest(
                    item.getId(), new BigDecimal("20.00"), "kg", new BigDecimal("120.00"),
                    LocalDate.now(), "Go-live balance"
            ));
            assertEquals(0, new BigDecimal("20.0000").compareTo(opened.quantityOnHand()));
            assertEquals(0, new BigDecimal("2400.00").compareTo(opened.totalValue()));

            // Second opening stock entry for the same item must fail
            assertThrows(BusinessException.class, () -> inventoryService.recordOpeningStock(
                    new InventoryDtos.OpeningStockRequest(
                            item.getId(), new BigDecimal("5.00"), "kg", new BigDecimal("100.00"),
                            LocalDate.now(), "Duplicate opening"
                    )
            ));

            // Negative stock adjustment rejected
            assertThrows(InsufficientStockException.class, () -> inventoryService.recordAdjustment(
                    new InventoryDtos.CreateAdjustmentRequest(
                            item.getId(), "DECREASE", new BigDecimal("25.00"), "kg",
                            "Over deduction", LocalDate.now(), "PHYSICAL_COUNT_CORRECTION", "Exceeds stock"
                    )
            ));

            // Valid decrease adjustment with reason code
            inventoryService.recordAdjustment(new InventoryDtos.CreateAdjustmentRequest(
                    item.getId(), "DECREASE", new BigDecimal("500"), "g",
                    "Spillage during weighing", LocalDate.now(), "LOSS", "0.5 kg lost"
            ));
        });

        StockBalance sb = stockBalanceRepository.findById(item.getId()).orElseThrow();
        assertEquals(0, new BigDecimal("19.5000").compareTo(sb.getQuantityOnHand()));
        assertEquals(0, new BigDecimal("2340.00").compareTo(sb.getTotalValue()));

        var rec = inventoryService.reconcileStock().stream()
                .filter(r -> r.inventoryItemId().equals(item.getId()))
                .findFirst().orElseThrow();
        assertTrue(rec.reconciled());

        // Deactivate item -> adjustments rejected
        item.setActive(false);
        transactionTemplate.executeWithoutResult(s -> entityManager.merge(item));
        runAsAdmin(() -> assertThrows(BusinessException.class, () -> inventoryService.recordAdjustment(
                new InventoryDtos.CreateAdjustmentRequest(
                        item.getId(), "INCREASE", new BigDecimal("1.00"), "kg",
                        "Should fail inactive", LocalDate.now(), "OTHER", null
                )
        )));
    }

    @Test
    void carryingValueConsumesThreeUnitsTotalOneRupeeWithoutRoundingLoss() {
        User admin = userRepository.findByUsername("admin").orElseThrow();
        String code = "TEST-ONE-RUPEE-" + UUID.randomUUID().toString().substring(0, 6);
        InventoryItem item = inventoryService.createInventoryItem(new InventoryDtos.CreateInventoryItemRequest(
                code, "Three Unit One Rupee Item", InventoryItemType.RAW_MATERIAL, "piece", BigDecimal.ZERO
        ));

        inventoryService.recordReceiptWithTotalCost(
                item.getId(), new BigDecimal("3"), "piece", new BigDecimal("1.00"),
                StockTransactionType.OPENING, "TEST", item.getId(), "T-1R", LocalDate.now(), admin, "3 units = 1.00");

        StockBalance initial = stockBalanceRepository.findById(item.getId()).orElseThrow();
        assertEquals(0, new BigDecimal("3.0000").compareTo(initial.getQuantityOnHand()));
        assertEquals(0, new BigDecimal("1.00").compareTo(initial.getTotalValue()));
        assertEquals(0, new BigDecimal("0.3333").compareTo(initial.getAvgUnitCost()));

        var c1 = inventoryService.consumeStock(item.getId(), BigDecimal.ONE, "piece",
                StockTransactionType.PRODUCTION_ISSUE, "TEST", item.getId(), "T-1R-1", LocalDate.now(), admin, "c1");
        StockBalance b1 = stockBalanceRepository.findById(item.getId()).orElseThrow();
        assertEquals(0, new BigDecimal("0.33").compareTo(c1.totalCost()));
        assertEquals(0, new BigDecimal("2.0000").compareTo(b1.getQuantityOnHand()));
        assertEquals(0, new BigDecimal("0.67").compareTo(b1.getTotalValue()));
        assertEquals(0, new BigDecimal("0.3350").compareTo(b1.getAvgUnitCost()));

        var c2 = inventoryService.consumeStock(item.getId(), BigDecimal.ONE, "piece",
                StockTransactionType.PRODUCTION_ISSUE, "TEST", item.getId(), "T-1R-2", LocalDate.now(), admin, "c2");
        StockBalance b2 = stockBalanceRepository.findById(item.getId()).orElseThrow();
        assertEquals(0, new BigDecimal("0.34").compareTo(c2.totalCost()));
        assertEquals(0, new BigDecimal("1.0000").compareTo(b2.getQuantityOnHand()));
        assertEquals(0, new BigDecimal("0.33").compareTo(b2.getTotalValue()));
        assertEquals(0, new BigDecimal("0.3300").compareTo(b2.getAvgUnitCost()));

        var c3 = inventoryService.consumeStock(item.getId(), BigDecimal.ONE, "piece",
                StockTransactionType.PRODUCTION_ISSUE, "TEST", item.getId(), "T-1R-3", LocalDate.now(), admin, "c3");
        StockBalance b3 = stockBalanceRepository.findById(item.getId()).orElseThrow();
        assertEquals(0, new BigDecimal("0.33").compareTo(c3.totalCost()));
        assertEquals(0, BigDecimal.ZERO.compareTo(b3.getQuantityOnHand()));
        assertEquals(0, new BigDecimal("0.00").compareTo(b3.getTotalValue()));
        assertEquals(0, new BigDecimal("0.0000").compareTo(b3.getAvgUnitCost()));

        BigDecimal totalConsumed = c1.totalCost().add(c2.totalCost()).add(c3.totalCost());
        assertEquals(0, new BigDecimal("1.00").compareTo(totalConsumed));

        var rec = inventoryService.reconcileStock().stream()
                .filter(r -> r.inventoryItemId().equals(item.getId()))
                .findFirst().orElseThrow();
        assertTrue(rec.reconciled());
        assertEquals(0, BigDecimal.ZERO.compareTo(rec.qtyDiscrepancy()));
        assertEquals(0, BigDecimal.ZERO.compareTo(rec.valueDiscrepancy()));
    }

    @Test
    void partialAndFinalConsumptionsAndWeightedAverageReceiptsReconcileExactly() {
        User admin = userRepository.findByUsername("admin").orElseThrow();

        // Scenario A: Partial consumption (1 of 3 @ ₹1.01) followed by full remaining (2 units)
        String codeA = "TEST-PARTIAL-" + UUID.randomUUID().toString().substring(0, 6);
        InventoryItem itemA = inventoryService.createInventoryItem(new InventoryDtos.CreateInventoryItemRequest(
                codeA, "Partial Full Item", InventoryItemType.RAW_MATERIAL, "piece", BigDecimal.ZERO
        ));
        inventoryService.recordReceiptWithTotalCost(
                itemA.getId(), new BigDecimal("3"), "piece", new BigDecimal("1.01"),
                StockTransactionType.OPENING, "TEST", itemA.getId(), "T-A0", LocalDate.now(), admin, "init");

        var partA = inventoryService.consumeStock(itemA.getId(), BigDecimal.ONE, "piece",
                StockTransactionType.DISPATCH, "TEST", itemA.getId(), "T-A1", LocalDate.now(), admin, "partial");
        assertEquals(0, new BigDecimal("0.34").compareTo(partA.totalCost()));
        StockBalance afterPartA = stockBalanceRepository.findById(itemA.getId()).orElseThrow();
        assertEquals(0, new BigDecimal("0.67").compareTo(afterPartA.getTotalValue()));
        assertEquals(0, new BigDecimal("0.3350").compareTo(afterPartA.getAvgUnitCost()));

        var remA = inventoryService.consumeStock(itemA.getId(), new BigDecimal("2"), "piece",
                StockTransactionType.DISPATCH, "TEST", itemA.getId(), "T-A2", LocalDate.now(), admin, "remaining");
        assertEquals(0, new BigDecimal("0.67").compareTo(remA.totalCost()));
        assertEquals(0, new BigDecimal("1.01").compareTo(partA.totalCost().add(remA.totalCost())));
        StockBalance finalA = stockBalanceRepository.findById(itemA.getId()).orElseThrow();
        assertEquals(0, new BigDecimal("0.00").compareTo(finalA.getTotalValue()));
        assertEquals(0, BigDecimal.ZERO.compareTo(finalA.getQuantityOnHand()));

        // Scenario B: Small-unit fractional consumption absorbing remaining value (300 units @ ₹1.00, 100+100+100)
        String codeB = "TEST-FINAL-REM-" + UUID.randomUUID().toString().substring(0, 6);
        InventoryItem itemB = inventoryService.createInventoryItem(new InventoryDtos.CreateInventoryItemRequest(
                codeB, "Final Absorb Item", InventoryItemType.PACKAGING_MATERIAL, "piece", BigDecimal.ZERO
        ));
        inventoryService.recordReceiptWithTotalCost(
                itemB.getId(), new BigDecimal("300"), "piece", new BigDecimal("1.00"),
                StockTransactionType.OPENING, "TEST", itemB.getId(), "T-B0", LocalDate.now(), admin, "init");
        var b1 = inventoryService.consumeStock(itemB.getId(), new BigDecimal("100"), "piece",
                StockTransactionType.PACKAGING_CONSUMPTION, "TEST", itemB.getId(), "T-B1", LocalDate.now(), admin, "b1");
        var b2 = inventoryService.consumeStock(itemB.getId(), new BigDecimal("100"), "piece",
                StockTransactionType.PACKAGING_CONSUMPTION, "TEST", itemB.getId(), "T-B2", LocalDate.now(), admin, "b2");
        var b3 = inventoryService.consumeStock(itemB.getId(), new BigDecimal("100"), "piece",
                StockTransactionType.PACKAGING_CONSUMPTION, "TEST", itemB.getId(), "T-B3", LocalDate.now(), admin, "b3");
        assertEquals(0, new BigDecimal("0.33").compareTo(b1.totalCost()));
        assertEquals(0, new BigDecimal("0.34").compareTo(b2.totalCost()));
        assertEquals(0, new BigDecimal("0.33").compareTo(b3.totalCost()));
        assertEquals(0, new BigDecimal("1.00").compareTo(b1.totalCost().add(b2.totalCost()).add(b3.totalCost())));
        StockBalance finalB = stockBalanceRepository.findById(itemB.getId()).orElseThrow();
        assertEquals(0, new BigDecimal("0.00").compareTo(finalB.getTotalValue()));

        // Scenario C: Weighted-average receipts followed by multiple uneven consumptions
        String codeC = "TEST-WAVG-MULT-" + UUID.randomUUID().toString().substring(0, 6);
        InventoryItem itemC = inventoryService.createInventoryItem(new InventoryDtos.CreateInventoryItemRequest(
                codeC, "Weighted Avg Multi Consume", InventoryItemType.RAW_MATERIAL, "kg", BigDecimal.ZERO
        ));
        inventoryService.recordReceipt(itemC.getId(), new BigDecimal("10"), "kg", new BigDecimal("12.34"),
                StockTransactionType.OPENING, "TEST", itemC.getId(), "T-C0", LocalDate.now(), admin, "r1"); // 123.40
        inventoryService.recordReceipt(itemC.getId(), new BigDecimal("7"), "kg", new BigDecimal("15.77"),
                StockTransactionType.PURCHASE_RECEIPT, "TEST", itemC.getId(), "T-C1", LocalDate.now(), admin, "r2"); // 110.39 => 17kg, 233.79

        var w1 = inventoryService.consumeStock(itemC.getId(), new BigDecimal("3"), "kg",
                StockTransactionType.PRODUCTION_ISSUE, "TEST", itemC.getId(), "T-C2", LocalDate.now(), admin, "w1");
        StockBalance balC1 = stockBalanceRepository.findById(itemC.getId()).orElseThrow();
        assertTrue(balC1.getTotalValue().compareTo(BigDecimal.ZERO) >= 0);

        var w2 = inventoryService.consumeStock(itemC.getId(), new BigDecimal("4"), "kg",
                StockTransactionType.PRODUCTION_ISSUE, "TEST", itemC.getId(), "T-C3", LocalDate.now(), admin, "w2");
        var w3 = inventoryService.consumeStock(itemC.getId(), new BigDecimal("5"), "kg",
                StockTransactionType.PRODUCTION_ISSUE, "TEST", itemC.getId(), "T-C4", LocalDate.now(), admin, "w3");
        var w4 = inventoryService.consumeStock(itemC.getId(), new BigDecimal("5"), "kg",
                StockTransactionType.PRODUCTION_ISSUE, "TEST", itemC.getId(), "T-C5", LocalDate.now(), admin, "w4");

        BigDecimal sumConsumed = w1.totalCost().add(w2.totalCost()).add(w3.totalCost()).add(w4.totalCost());
        assertEquals(0, new BigDecimal("233.79").compareTo(sumConsumed));
        StockBalance finalC = stockBalanceRepository.findById(itemC.getId()).orElseThrow();
        assertEquals(0, BigDecimal.ZERO.compareTo(finalC.getQuantityOnHand()));
        assertEquals(0, new BigDecimal("0.00").compareTo(finalC.getTotalValue()));

        for (Long id : List.of(itemA.getId(), itemB.getId(), itemC.getId())) {
            var row = inventoryService.reconcileStock().stream()
                    .filter(r -> r.inventoryItemId().equals(id))
                    .findFirst().orElseThrow();
            assertTrue(row.reconciled(), "Reconciliation failed for item " + id);
            assertEquals(0, BigDecimal.ZERO.compareTo(row.qtyDiscrepancy()));
            assertEquals(0, BigDecimal.ZERO.compareTo(row.valueDiscrepancy()));
        }
    }
}
