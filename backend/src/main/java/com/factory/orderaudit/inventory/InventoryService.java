package com.factory.orderaudit.inventory;

import com.factory.orderaudit.audit.AuditService;
import com.factory.orderaudit.common.PageResponse;
import com.factory.orderaudit.exception.BusinessException;
import com.factory.orderaudit.exception.InsufficientStockException;
import com.factory.orderaudit.exception.ResourceNotFoundException;
import com.factory.orderaudit.product.UnitConversionService;
import com.factory.orderaudit.product.UnitOfMeasureRepository;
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
import java.util.Set;
import java.util.UUID;

import static com.factory.orderaudit.inventory.InventoryDtos.*;

@Service
@RequiredArgsConstructor
public class InventoryService {

    private static final Set<String> ALLOWED_REASON_CODES = Set.of(
            "PHYSICAL_COUNT_CORRECTION", "DAMAGE", "EXPIRY", "LOSS", "FOUND_STOCK", "OTHER"
    );

    private final InventoryItemRepository inventoryItemRepository;
    private final StockBalanceRepository stockBalanceRepository;
    private final StockLedgerRepository stockLedgerRepository;
    private final StockAdjustmentRepository stockAdjustmentRepository;
    private final UnitConversionService unitConversionService;
    private final UnitOfMeasureRepository unitRepository;
    private final UserService userService;
    private final AuditService auditService;

    @Transactional
    public InventoryItem createInventoryItem(CreateInventoryItemRequest request) {
        if (inventoryItemRepository.findByCode(request.code().trim()).isPresent()) {
            throw new BusinessException("Inventory item code already exists: " + request.code());
        }
        String unit = request.unitCode().trim().toLowerCase();
        unitRepository.findById(unit)
                .orElseThrow(() -> new BusinessException("Unknown unit code: " + unit));

        InventoryItem item = new InventoryItem();
        item.setCode(request.code().trim());
        item.setName(request.name().trim());
        item.setItemType(request.itemType());
        item.setUnitCode(unit);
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
    public StockSummaryDto recordOpeningStock(OpeningStockRequest request) {
        User currentUser = userService.getCurrentUser();
        if (request.quantity() == null || request.quantity().compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException("Opening stock quantity cannot be negative");
        }
        if (request.unitCost() == null || request.unitCost().compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException("Opening stock unit cost cannot be negative");
        }

        StockBalance balance = stockBalanceRepository.findWithLockByInventoryItemId(request.inventoryItemId())
                .orElseThrow(() -> new ResourceNotFoundException("Stock balance not found for item: " + request.inventoryItemId()));
        InventoryItem item = balance.getInventoryItem();
        if (!item.isActive()) {
            throw new BusinessException("Cannot initialize opening stock for inactive item: " + item.getName());
        }
        if (stockLedgerRepository.existsByInventoryItemIdAndTransactionType(item.getId(), StockTransactionType.OPENING)) {
            throw new BusinessException("Opening stock already initialized for item " + item.getCode() + "; use stock adjustments instead.");
        }
        if (balance.getQuantityOnHand().compareTo(BigDecimal.ZERO) > 0 || stockLedgerRepository.existsByInventoryItemId(item.getId())) {
            throw new BusinessException("Item " + item.getCode() + " already has ledger activity; opening stock must be set before other movements.");
        }

        String unit = (request.unitCode() != null && !request.unitCode().isBlank())
                ? request.unitCode().trim().toLowerCase()
                : item.getUnitCode();
        BigDecimal qtyInBase = request.quantity().compareTo(BigDecimal.ZERO) == 0
                ? BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP)
                : unitConversionService.convert(request.quantity(), unit, item.getUnitCode());
        BigDecimal totalCost = request.quantity().multiply(request.unitCost()).setScale(2, RoundingMode.HALF_UP);
        BigDecimal effectiveUnitCost = qtyInBase.compareTo(BigDecimal.ZERO) > 0
                ? totalCost.divide(qtyInBase, 4, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);

        balance.setQuantityOnHand(qtyInBase);
        balance.setTotalValue(totalCost);
        balance.setAvgUnitCost(effectiveUnitCost);
        balance.setUpdatedAt(OffsetDateTime.now());
        stockBalanceRepository.save(balance);

        StockLedger ledger = new StockLedger();
        ledger.setInventoryItem(item);
        ledger.setTransactionType(StockTransactionType.OPENING);
        ledger.setQuantityDelta(qtyInBase);
        ledger.setBalanceAfter(qtyInBase);
        ledger.setUnitCode(item.getUnitCode());
        ledger.setUnitCost(effectiveUnitCost);
        ledger.setTotalCost(totalCost);
        ledger.setSourceDocType("OPENING_STOCK");
        ledger.setSourceDocId(item.getId());
        ledger.setSourceDocNumber("OPEN-" + item.getCode());
        ledger.setTransactionDate(request.asOfDate() != null ? request.asOfDate() : LocalDate.now());
        ledger.setCreatedBy(currentUser);
        ledger.setRemarks(request.remarks() != null && !request.remarks().isBlank()
                ? request.remarks().trim()
                : "Controlled opening stock initialization");
        stockLedgerRepository.save(ledger);

        auditService.log("OPENING_STOCK", item.getId(), "CREATED",
                "Opening stock initialized for " + item.getCode() + " qty=" + qtyInBase + " value=" + totalCost);
        return StockSummaryDto.from(balance);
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
        if (quantity == null || quantity.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("Receipt quantity must be positive");
        }
        if (unitCostInGivenUnit == null || unitCostInGivenUnit.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException("Receipt unit cost cannot be negative");
        }
        StockBalance balance = stockBalanceRepository.findWithLockByInventoryItemId(inventoryItemId)
                .orElseThrow(() -> new ResourceNotFoundException("Stock balance not found for item: " + inventoryItemId));
        BigDecimal qtyInBase = unitConversionService.convert(quantity, unitCode, balance.getInventoryItem().getUnitCode());
        BigDecimal totalIncomingCost = quantity.multiply(unitCostInGivenUnit).setScale(2, RoundingMode.HALF_UP);
        applyReceipt(balance, qtyInBase, totalIncomingCost, txType, sourceDocType, sourceDocId, sourceDocNumber, txDate, actor, remarks);
    }

    @Transactional
    public void recordReceiptWithTotalCost(
            Long inventoryItemId,
            BigDecimal quantity,
            String unitCode,
            BigDecimal totalCostInMoney,
            StockTransactionType txType,
            String sourceDocType,
            Long sourceDocId,
            String sourceDocNumber,
            LocalDate txDate,
            User actor,
            String remarks
    ) {
        if (quantity == null || quantity.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("Receipt quantity must be positive");
        }
        if (totalCostInMoney == null || totalCostInMoney.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException("Receipt total cost cannot be negative");
        }
        StockBalance balance = stockBalanceRepository.findWithLockByInventoryItemId(inventoryItemId)
                .orElseThrow(() -> new ResourceNotFoundException("Stock balance not found for item: " + inventoryItemId));
        BigDecimal qtyInBase = unitConversionService.convert(quantity, unitCode, balance.getInventoryItem().getUnitCode());
        BigDecimal roundedTotalCost = totalCostInMoney.setScale(2, RoundingMode.HALF_UP);
        applyReceipt(balance, qtyInBase, roundedTotalCost, txType, sourceDocType, sourceDocId, sourceDocNumber, txDate, actor, remarks);
    }

    private void applyReceipt(
            StockBalance balance,
            BigDecimal qtyInBase,
            BigDecimal totalIncomingCost,
            StockTransactionType txType,
            String sourceDocType,
            Long sourceDocId,
            String sourceDocNumber,
            LocalDate txDate,
            User actor,
            String remarks
    ) {
        InventoryItem item = balance.getInventoryItem();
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
    public void reverseReceipt(
            Long inventoryItemId,
            BigDecimal quantityInBase,
            BigDecimal originalTotalCost,
            String sourceDocType,
            Long sourceDocId,
            String sourceDocNumber,
            LocalDate txDate,
            User actor,
            String remarks
    ) {
        if (quantityInBase == null || quantityInBase.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("Reversal quantity must be positive");
        }
        StockBalance balance = stockBalanceRepository.findWithLockByInventoryItemId(inventoryItemId)
                .orElseThrow(() -> new ResourceNotFoundException("Stock balance not found for item: " + inventoryItemId));
        InventoryItem item = balance.getInventoryItem();

        if (balance.getQuantityOnHand().compareTo(quantityInBase) < 0) {
            throw new InsufficientStockException(item.getName(), balance.getQuantityOnHand(), quantityInBase);
        }

        BigDecimal newQty = balance.getQuantityOnHand().subtract(quantityInBase).setScale(4, RoundingMode.HALF_UP);
        BigDecimal newValue = balance.getTotalValue().subtract(originalTotalCost).setScale(2, RoundingMode.HALF_UP);
        if (newValue.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException("Cannot reverse receipt for " + item.getName() + ": remaining inventory value would become negative");
        }
        BigDecimal effectiveUnitCost = originalTotalCost.divide(quantityInBase, 4, RoundingMode.HALF_UP);
        BigDecimal newAvgCost = newQty.compareTo(BigDecimal.ZERO) > 0
                ? newValue.divide(newQty, 4, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);

        balance.setQuantityOnHand(newQty);
        balance.setTotalValue(newQty.compareTo(BigDecimal.ZERO) == 0 ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP) : newValue);
        balance.setAvgUnitCost(newAvgCost);
        balance.setUpdatedAt(OffsetDateTime.now());
        stockBalanceRepository.save(balance);

        StockLedger ledger = new StockLedger();
        ledger.setInventoryItem(item);
        ledger.setTransactionType(StockTransactionType.STOCK_REVERSAL);
        ledger.setQuantityDelta(quantityInBase.negate());
        ledger.setBalanceAfter(newQty);
        ledger.setUnitCode(item.getUnitCode());
        ledger.setUnitCost(effectiveUnitCost);
        ledger.setTotalCost(originalTotalCost.setScale(2, RoundingMode.HALF_UP));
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
        if (quantity == null || quantity.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("Consumption quantity must be positive");
        }
        StockBalance balance = stockBalanceRepository.findWithLockByInventoryItemId(inventoryItemId)
                .orElseThrow(() -> new ResourceNotFoundException("Stock balance not found for item: " + inventoryItemId));
        InventoryItem item = balance.getInventoryItem();

        BigDecimal qtyInBase = unitConversionService.convert(quantity, unitCode, item.getUnitCode());
        BigDecimal currentQty = balance.getQuantityOnHand();
        if (currentQty.compareTo(qtyInBase) < 0) {
            throw new InsufficientStockException(item.getName(), currentQty, qtyInBase);
        }
        BigDecimal currentValue = balance.getTotalValue();
        if (currentValue.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException("Negative inventory carrying value detected for item: " + item.getName());
        }

        BigDecimal newQty = currentQty.subtract(qtyInBase).setScale(4, RoundingMode.HALF_UP);
        // Derive consumption cost from authoritative carrying totalValue to avoid cumulative unit-cost rounding drift.
        BigDecimal totalCost;
        if (newQty.compareTo(BigDecimal.ZERO) == 0) {
            totalCost = currentValue.setScale(2, RoundingMode.HALF_UP);
        } else {
            totalCost = currentValue.multiply(qtyInBase)
                    .divide(currentQty, 2, RoundingMode.HALF_UP);
            if (totalCost.compareTo(currentValue) > 0) {
                totalCost = currentValue.setScale(2, RoundingMode.HALF_UP);
            }
        }

        BigDecimal newValue = currentValue.subtract(totalCost).setScale(2, RoundingMode.HALF_UP);
        if (newValue.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException("Inventory value cannot become negative for item: " + item.getName());
        }
        BigDecimal unitCost = totalCost.divide(qtyInBase, 4, RoundingMode.HALF_UP);
        BigDecimal newAvgCost = newQty.compareTo(BigDecimal.ZERO) > 0
                ? newValue.divide(newQty, 4, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);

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
        if (!item.isActive()) {
            throw new BusinessException("Cannot adjust stock for inactive inventory item: " + item.getName());
        }

        String type = request.adjustmentType().trim().toUpperCase();
        if (!"INCREASE".equals(type) && !"DECREASE".equals(type)) {
            throw new BusinessException("Adjustment type must be INCREASE or DECREASE");
        }

        String reasonCode = (request.reasonCode() != null && !request.reasonCode().isBlank())
                ? request.reasonCode().trim().toUpperCase()
                : "OTHER";
        if (!ALLOWED_REASON_CODES.contains(reasonCode)) {
            throw new BusinessException("Unsupported adjustment reason code: " + reasonCode);
        }

        LocalDate date = request.adjustmentDate() != null ? request.adjustmentDate() : LocalDate.now();
        String adjNumber = "ADJ-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        String combinedRemarks = (request.remarks() != null && !request.remarks().isBlank())
                ? request.reason().trim() + " (" + request.remarks().trim() + ")"
                : request.reason().trim();

        StockAdjustment adj = new StockAdjustment();
        adj.setAdjustmentNumber(adjNumber);
        adj.setInventoryItem(item);
        adj.setAdjustmentType(type);
        adj.setQuantity(request.quantity());
        adj.setUnitCode(request.unitCode().trim().toLowerCase());
        adj.setReasonCode(reasonCode);
        adj.setReason(request.reason().trim());
        adj.setRemarks(request.remarks() != null && !request.remarks().isBlank() ? request.remarks().trim() : null);
        adj.setAdjustmentDate(date);
        adj.setCreatedBy(currentUser);
        StockAdjustment saved = stockAdjustmentRepository.save(adj);

        if ("INCREASE".equals(type)) {
            StockBalance currentBalance = stockBalanceRepository.findWithLockByInventoryItemId(item.getId())
                    .orElseThrow(() -> new ResourceNotFoundException("Stock balance missing"));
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
                    combinedRemarks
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
                    combinedRemarks
            );
        }
        auditService.log("STOCK_ADJUSTMENT", saved.getId(), "CREATED",
                adjNumber + " " + type + " [" + reasonCode + "] " + request.quantity() + " " + request.unitCode() + " for " + item.getName());
    }

    @Transactional(readOnly = true)
    public List<InventoryItemDto> listItems(InventoryItemType itemType) {
        List<InventoryItem> items = (itemType != null)
                ? inventoryItemRepository.findByItemTypeOrderByNameAsc(itemType)
                : inventoryItemRepository.findAllByOrderByItemTypeAscNameAsc();
        return items.stream().map(InventoryItemDto::from).toList();
    }

    @Transactional(readOnly = true)
    public InventoryItemDetailsDto getItemDetails(Long inventoryItemId) {
        StockBalance sb = stockBalanceRepository.findById(inventoryItemId)
                .orElseThrow(() -> new ResourceNotFoundException("Inventory item not found: " + inventoryItemId));
        List<StockLedgerDto> recent = stockLedgerRepository
                .findTop50ByInventoryItemIdOrderByTransactionDateDescIdDesc(inventoryItemId)
                .stream()
                .map(StockLedgerDto::from)
                .toList();
        return new InventoryItemDetailsDto(StockSummaryDto.from(sb), recent);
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
        return getLowStockAlerts(null, false);
    }

    @Transactional(readOnly = true)
    public List<StockSummaryDto> getLowStockAlerts(InventoryItemType itemType, boolean outOfStockOnly) {
        return stockBalanceRepository.findLowStockItems().stream()
                .map(StockSummaryDto::from)
                .filter(s -> itemType == null || s.itemType() == itemType)
                .filter(s -> !outOfStockOnly || s.outOfStock())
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
        return balances.stream().map(this::buildReconciliationRow).toList();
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

        if (row.qtyDiscrepancy().compareTo(BigDecimal.ZERO) != 0) {
            BigDecimal absDiff = row.qtyDiscrepancy().abs();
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
            adj.setReasonCode("PHYSICAL_COUNT_CORRECTION");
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
