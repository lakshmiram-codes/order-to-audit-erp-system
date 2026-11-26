package com.factory.orderaudit.inventory;

import com.factory.orderaudit.audit.AuditService;
import com.factory.orderaudit.common.PageResponse;
import com.factory.orderaudit.exception.BusinessException;
import com.factory.orderaudit.exception.InsufficientStockException;
import com.factory.orderaudit.exception.ResourceNotFoundException;
import com.factory.orderaudit.product.UnitConversionService;
import com.factory.orderaudit.user.User;
import com.factory.orderaudit.user.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static com.factory.orderaudit.inventory.InventoryDtos.*;

@Service
@RequiredArgsConstructor
public class InventoryService {

    private final InventoryItemRepository inventoryItemRepository;
    private final StockBalanceRepository stockBalanceRepository;
    private final StockLedgerRepository stockLedgerRepository;
    private final StockAdjustmentRepository stockAdjustmentRepository;
    private final UnitConversionService unitConversionService;
    private final UserService userService;
    private final AuditService auditService;

    @Transactional
    public InventoryItem createInventoryItem(CreateInventoryItemRequest request) {
        if (inventoryItemRepository.findByCode(request.code()).isPresent()) {
            throw new BusinessException("Inventory item code already exists: " + request.code());
        }
        InventoryItem item = new InventoryItem();
        item.setCode(request.code().trim());
        item.setName(request.name().trim());
        item.setItemType(request.itemType());
        item.setUnitCode(request.unitCode().trim().toLowerCase());
        item.setReorderLevel(request.reorderLevel());
        InventoryItem saved = inventoryItemRepository.save(item);

        StockBalance balance = new StockBalance();
        balance.setInventoryItem(saved);
        balance.setQuantityOnHand(BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP));
        balance.setAvgUnitCost(BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP));
        balance.setTotalValue(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
        stockBalanceRepository.save(balance);

        return saved;
    }

    @Transactional
    public StockBalance ensureBalanceExists(InventoryItem item) {
        return stockBalanceRepository.findWithLockByInventoryItemId(item.getId())
                .orElseGet(() -> {
                    StockBalance balance = new StockBalance();
                    balance.setInventoryItem(item);
                    balance.setQuantityOnHand(BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP));
                    balance.setAvgUnitCost(BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP));
                    balance.setTotalValue(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
                    return stockBalanceRepository.save(balance);
                });
    }

    @Transactional
    public void recordReceipt(
            Long inventoryItemId,
            BigDecimal quantity,
            String unitCode,
            BigDecimal unitCostInGivenUnit,
            StockTransactionType txType,
            String sourceDocType,
            Long sourceDocId,
            String sourceDocNumber,
            LocalDate txDate,
            User actor,
            String remarks
    ) {
        if (quantity.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("Receipt quantity must be positive");
        }
        StockBalance balance = stockBalanceRepository.findWithLockByInventoryItemId(inventoryItemId)
                .orElseThrow(() -> new ResourceNotFoundException("Stock balance not found for item: " + inventoryItemId));
        InventoryItem item = balance.getInventoryItem();

        BigDecimal qtyInBase = unitConversionService.convert(quantity, unitCode, item.getUnitCode());
        BigDecimal totalIncomingCost = quantity.multiply(unitCostInGivenUnit).setScale(2, RoundingMode.HALF_UP);
        BigDecimal effectiveUnitCost = totalIncomingCost.divide(qtyInBase, 4, RoundingMode.HALF_UP);

        BigDecimal oldQty = balance.getQuantityOnHand();
        BigDecimal oldValue = balance.getTotalValue();

        BigDecimal newQty = oldQty.add(qtyInBase).setScale(4, RoundingMode.HALF_UP);
        BigDecimal newValue = oldValue.add(totalIncomingCost).setScale(2, RoundingMode.HALF_UP);
        BigDecimal newAvgCost = newQty.compareTo(BigDecimal.ZERO) > 0
                ? newValue.divide(newQty, 4, RoundingMode.HALF_UP)
                : effectiveUnitCost;

        balance.setQuantityOnHand(newQty);
        balance.setTotalValue(newValue);
        balance.setAvgUnitCost(newAvgCost);
        balance.setUpdatedAt(OffsetDateTime.now());
        stockBalanceRepository.save(balance);

        StockLedger ledger = new StockLedger();
        ledger.setInventoryItem(item);
        ledger.setTransactionType(txType);
        ledger.setQuantityDelta(qtyInBase);
        ledger.setBalanceAfter(newQty);
        ledger.setUnitCode(item.getUnitCode());
        ledger.setUnitCost(effectiveUnitCost);
        ledger.setTotalCost(totalIncomingCost);
        ledger.setSourceDocType(sourceDocType);
        ledger.setSourceDocId(sourceDocId);
        ledger.setSourceDocNumber(sourceDocNumber);
        ledger.setTransactionDate(txDate != null ? txDate : LocalDate.now());
        ledger.setCreatedBy(actor);
        ledger.setRemarks(remarks);
        stockLedgerRepository.save(ledger);
    }

    @Transactional
    public StockConsumptionResult consumeStock(
            Long inventoryItemId,
            BigDecimal quantity,
            String unitCode,
            StockTransactionType txType,
            String sourceDocType,
            Long sourceDocId,
            String sourceDocNumber,
            LocalDate txDate,
            User actor,
            String remarks
    ) {
        if (quantity.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("Consumption quantity must be positive");
        }
        StockBalance balance = stockBalanceRepository.findWithLockByInventoryItemId(inventoryItemId)
                .orElseThrow(() -> new ResourceNotFoundException("Stock balance not found for item: " + inventoryItemId));
        InventoryItem item = balance.getInventoryItem();

        BigDecimal qtyInBase = unitConversionService.convert(quantity, unitCode, item.getUnitCode());
        if (balance.getQuantityOnHand().compareTo(qtyInBase) < 0) {
            throw new InsufficientStockException(item.getName(), balance.getQuantityOnHand(), qtyInBase);
        }

        BigDecimal unitCost = balance.getAvgUnitCost();
        BigDecimal totalCost = qtyInBase.multiply(unitCost).setScale(2, RoundingMode.HALF_UP);

        BigDecimal newQty = balance.getQuantityOnHand().subtract(qtyInBase).setScale(4, RoundingMode.HALF_UP);
        BigDecimal newValue = newQty.compareTo(BigDecimal.ZERO) == 0
                ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                : balance.getTotalValue().subtract(totalCost).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        BigDecimal newAvgCost = newQty.compareTo(BigDecimal.ZERO) > 0
                ? newValue.divide(newQty, 4, RoundingMode.HALF_UP)
                : unitCost;

        balance.setQuantityOnHand(newQty);
        balance.setTotalValue(newValue);
        balance.setAvgUnitCost(newAvgCost);
        balance.setUpdatedAt(OffsetDateTime.now());
        stockBalanceRepository.save(balance);

        StockLedger ledger = new StockLedger();
        ledger.setInventoryItem(item);
        ledger.setTransactionType(txType);
        ledger.setQuantityDelta(qtyInBase.negate());
        ledger.setBalanceAfter(newQty);
        ledger.setUnitCode(item.getUnitCode());
        ledger.setUnitCost(unitCost);
        ledger.setTotalCost(totalCost);
        ledger.setSourceDocType(sourceDocType);
        ledger.setSourceDocId(sourceDocId);
        ledger.setSourceDocNumber(sourceDocNumber);
        ledger.setTransactionDate(txDate != null ? txDate : LocalDate.now());
        ledger.setCreatedBy(actor);
        ledger.setRemarks(remarks);
        stockLedgerRepository.save(ledger);

        return new StockConsumptionResult(qtyInBase, unitCost, totalCost);
    }

    @Transactional
    public void recordAdjustment(CreateAdjustmentRequest request) {
        User currentUser = userService.getCurrentUser();
        InventoryItem item = inventoryItemRepository.findById(request.inventoryItemId())
                .orElseThrow(() -> new ResourceNotFoundException("Inventory item not found: " + request.inventoryItemId()));

        String type = request.adjustmentType().trim().toUpperCase();
        if (!"INCREASE".equals(type) && !"DECREASE".equals(type)) {
            throw new BusinessException("Adjustment type must be INCREASE or DECREASE");
        }

        LocalDate date = request.adjustmentDate() != null ? request.adjustmentDate() : LocalDate.now();
        String adjNumber = "ADJ-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

        StockAdjustment adj = new StockAdjustment();
        adj.setAdjustmentNumber(adjNumber);
        adj.setInventoryItem(item);
        adj.setAdjustmentType(type);
        adj.setQuantity(request.quantity());
        adj.setUnitCode(request.unitCode());
        adj.setReason(request.reason());
        adj.setAdjustmentDate(date);
        adj.setCreatedBy(currentUser);
        StockAdjustment saved = stockAdjustmentRepository.save(adj);

        if ("INCREASE".equals(type)) {
            StockBalance currentBalance = stockBalanceRepository.findWithLockByInventoryItemId(item.getId())
                    .orElseThrow(() -> new ResourceNotFoundException("Stock balance missing"));
            // Convert adjustment quantity to base unit before multiplying by base-unit avgUnitCost
            BigDecimal qtyInBase = unitConversionService.convert(request.quantity(), request.unitCode(), item.getUnitCode());
            recordReceipt(
                    item.getId(),
                    qtyInBase,
                    item.getUnitCode(),
                    currentBalance.getAvgUnitCost(),
                    StockTransactionType.ADJUSTMENT_IN,
                    "STOCK_ADJUSTMENT",
                    saved.getId(),
                    adjNumber,
                    date,
                    currentUser,
                    request.reason()
            );
        } else {
            consumeStock(
                    item.getId(),
                    request.quantity(),
                    request.unitCode(),
                    StockTransactionType.ADJUSTMENT_OUT,
                    "STOCK_ADJUSTMENT",
                    saved.getId(),
                    adjNumber,
                    date,
                    currentUser,
                    request.reason()
            );
        }
        auditService.log("STOCK_ADJUSTMENT", saved.getId(), "CREATED",
                adjNumber + " " + type + " " + request.quantity() + " " + request.unitCode() + " for " + item.getName());
    }

    @Transactional(readOnly = true)
    public List<InventoryItemDto> listItems(InventoryItemType itemType) {
        List<InventoryItem> items = (itemType != null)
                ? inventoryItemRepository.findByItemTypeOrderByNameAsc(itemType)
                : inventoryItemRepository.findAllByOrderByItemTypeAscNameAsc();
        return items.stream().map(InventoryItemDto::from).toList();
    }

    @Transactional(readOnly = true)
    public List<StockSummaryDto> getStockSummary(InventoryItemType itemType, String search) {
        String s = (search != null && !search.isBlank()) ? search.trim() : null;
        return stockBalanceRepository.searchSummary(itemType, s).stream()
                .map(StockSummaryDto::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<StockSummaryDto> getLowStockAlerts() {
        return stockBalanceRepository.findLowStockItems().stream()
                .map(StockSummaryDto::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public PageResponse<StockLedgerDto> getLedger(
            Long itemId,
            InventoryItemType itemType,
            LocalDate fromDate,
            LocalDate toDate,
            int page,
            int size
    ) {
        return PageResponse.from(
                stockLedgerRepository.searchLedger(itemId, itemType, fromDate, toDate, PageRequest.of(page, size))
                        .map(StockLedgerDto::from)
        );
    }

    @Transactional(readOnly = true)
    public BigDecimal getAvailableStockForProduct(Long productId) {
        return inventoryItemRepository.findByProductIdOrderByIdAsc(productId).stream()
                .map(ii -> stockBalanceRepository.findById(ii.getId())
                        .map(StockBalance::getQuantityOnHand)
                        .orElse(BigDecimal.ZERO))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Transactional(readOnly = true)
    public BigDecimal getAvailableStockForPackSize(Long productId, Long packSizeId) {
        return inventoryItemRepository.resolveFinishedGoodItem(productId, packSizeId)
                .flatMap(ii -> stockBalanceRepository.findById(ii.getId()))
                .map(StockBalance::getQuantityOnHand)
                .orElse(BigDecimal.ZERO);
    }

    @Transactional(readOnly = true)
    public List<StockReconciliationDto> reconcileStock() {
        List<StockBalance> balances = stockBalanceRepository.searchSummary(null, null);
        return balances.stream().map(sb -> buildReconciliationRow(sb)).toList();
    }

    @Transactional
    public StockReconciliationDto reconcileItem(Long inventoryItemId, String reason) {
        User currentUser = userService.getCurrentUser();
        StockBalance sb = stockBalanceRepository.findWithLockByInventoryItemId(inventoryItemId)
                .orElseThrow(() -> new ResourceNotFoundException("Stock balance not found: " + inventoryItemId));
        StockReconciliationDto row = buildReconciliationRow(sb);
        if (row.reconciled()) {
            return row;
        }

        // If quantity differs, create an explicit audited StockAdjustment + StockLedger entry rather than overwriting silently
        if (row.qtyDiscrepancy().compareTo(BigDecimal.ZERO) != 0) {
            BigDecimal absDiff = row.qtyDiscrepancy().abs();
            // qtyDiscrepancy = balanceQty - ledgerQty; if > 0, ledger needs INCREASE to match balance; if < 0, DECREASE
            String adjType = row.qtyDiscrepancy().compareTo(BigDecimal.ZERO) > 0 ? "INCREASE" : "DECREASE";
            String adjReason = (reason != null && !reason.isBlank())
                    ? reason.trim()
                    : "Audited ledger reconciliation (" + adjType + " " + absDiff + " " + sb.getInventoryItem().getUnitCode() + ")";
            String adjNumber = "REC-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
            StockAdjustment adj = new StockAdjustment();
            adj.setAdjustmentNumber(adjNumber);
            adj.setInventoryItem(sb.getInventoryItem());
            adj.setAdjustmentType(adjType);
            adj.setQuantity(absDiff);
            adj.setUnitCode(sb.getInventoryItem().getUnitCode());
            adj.setReason(adjReason);
            adj.setAdjustmentDate(LocalDate.now());
            adj.setCreatedBy(currentUser);
            StockAdjustment savedAdj = stockAdjustmentRepository.save(adj);

            StockLedger ledger = new StockLedger();
            ledger.setInventoryItem(sb.getInventoryItem());
            ledger.setTransactionType("INCREASE".equals(adjType)
                    ? StockTransactionType.ADJUSTMENT_IN
                    : StockTransactionType.ADJUSTMENT_OUT);
            BigDecimal signedDelta = row.qtyDiscrepancy();
            ledger.setQuantityDelta(signedDelta);
            ledger.setBalanceAfter(sb.getQuantityOnHand());
            ledger.setUnitCode(sb.getInventoryItem().getUnitCode());
            ledger.setUnitCost(sb.getAvgUnitCost());
            ledger.setTotalCost(absDiff.multiply(sb.getAvgUnitCost()).setScale(2, RoundingMode.HALF_UP));
            ledger.setSourceDocType("STOCK_RECONCILIATION");
            ledger.setSourceDocId(savedAdj.getId());
            ledger.setSourceDocNumber(adjNumber);
            ledger.setTransactionDate(LocalDate.now());
            ledger.setCreatedBy(currentUser);
            ledger.setRemarks(adjReason);
            stockLedgerRepository.save(ledger);

            BigDecimal newLedgerValue = row.ledgerValue().add(
                    "INCREASE".equals(adjType) ? ledger.getTotalCost() : ledger.getTotalCost().negate());
            sb.setTotalValue(newLedgerValue.max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP));
            stockBalanceRepository.save(sb);

            auditService.log("STOCK_RECONCILIATION", sb.getInventoryItem().getId(), "RECONCILED",
                    adjNumber + " qtyDiscrepancy=" + row.qtyDiscrepancy() + " reason=" + adjReason);
        } else if (row.valueDiscrepancy().compareTo(BigDecimal.ZERO) != 0) {
            sb.setTotalValue(row.ledgerValue());
            if (sb.getQuantityOnHand().compareTo(BigDecimal.ZERO) > 0) {
                sb.setAvgUnitCost(row.ledgerValue().divide(sb.getQuantityOnHand(), 4, RoundingMode.HALF_UP));
            }
            stockBalanceRepository.save(sb);
            auditService.log("STOCK_RECONCILIATION", sb.getInventoryItem().getId(), "VALUE_RECONCILED",
                    "Aligned total_value to ledgerValue=" + row.ledgerValue());
        }

        return buildReconciliationRow(stockBalanceRepository.findWithLockByInventoryItemId(inventoryItemId).orElseThrow());
    }

    private StockReconciliationDto buildReconciliationRow(StockBalance sb) {
        InventoryItem item = sb.getInventoryItem();
        List<StockLedger> entries = stockLedgerRepository.findByInventoryItemIdOrderByTransactionDateAscIdAsc(item.getId());

        BigDecimal ledgerQty = BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);
        BigDecimal ledgerValue = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        for (StockLedger sl : entries) {
            ledgerQty = ledgerQty.add(sl.getQuantityDelta());
            if (sl.getQuantityDelta().compareTo(BigDecimal.ZERO) >= 0) {
                ledgerValue = ledgerValue.add(sl.getTotalCost());
            } else {
                ledgerValue = ledgerValue.subtract(sl.getTotalCost());
            }
        }
        ledgerQty = ledgerQty.setScale(4, RoundingMode.HALF_UP);
        ledgerValue = ledgerValue.setScale(2, RoundingMode.HALF_UP);

        BigDecimal qtyDisc = sb.getQuantityOnHand().subtract(ledgerQty).setScale(4, RoundingMode.HALF_UP);
        BigDecimal valDisc = sb.getTotalValue().subtract(ledgerValue).setScale(2, RoundingMode.HALF_UP);
        boolean reconciled = qtyDisc.compareTo(BigDecimal.ZERO) == 0 && valDisc.compareTo(BigDecimal.ZERO) == 0;

        return new StockReconciliationDto(
                item.getId(),
                item.getCode(),
                item.getName(),
                item.getItemType(),
                item.getUnitCode(),
                sb.getQuantityOnHand(),
                ledgerQty,
                qtyDisc,
                sb.getTotalValue(),
                ledgerValue,
                valDisc,
                reconciled
        );
    }
}
