package com.factory.orderaudit.production;

import com.factory.orderaudit.audit.AuditService;
import com.factory.orderaudit.bom.*;
import com.factory.orderaudit.config.AppProperties;
import com.factory.orderaudit.costing.CostingService;
import com.factory.orderaudit.exception.BusinessException;
import com.factory.orderaudit.exception.InsufficientStockException;
import com.factory.orderaudit.exception.ResourceNotFoundException;
import com.factory.orderaudit.inventory.*;
import com.factory.orderaudit.product.*;
import com.factory.orderaudit.user.User;
import com.factory.orderaudit.user.UserRepository;
import com.factory.orderaudit.user.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.factory.orderaudit.inventory.InventoryDtos.StockConsumptionResult;
import static com.factory.orderaudit.inventory.InventoryDtos.StockLedgerDto;
import static com.factory.orderaudit.production.ProductionDtos.*;

@Service
@RequiredArgsConstructor
public class ProductionService {

    private final ProductionRunRepository runRepository;
    private final ProductionOutputRepository outputRepository;
    private final ProductionExpenseRepository expenseRepository;
    private final ProductRepository productRepository;
    private final ProductPackSizeRepository packSizeRepository;
    private final BomRepository bomRepository;
    private final BomService bomService;
    private final BomCalculationService bomCalculationService;
    private final ProductionVarianceService varianceService;
    private final InventoryItemRepository inventoryItemRepository;
    private final StockBalanceRepository stockBalanceRepository;
    private final StockLedgerRepository stockLedgerRepository;
    private final InventoryService inventoryService;
    private final UnitConversionService unitConversionService;
    private final CostingService costingService;
    private final UserService userService;
    private final UserRepository userRepository;
    private final AuditService auditService;
    private final AppProperties appProperties;

    // -------------------------------------------------------------------------
    // Phase 7: Create Draft / Planned Production Run (and legacy /production-runs)
    // -------------------------------------------------------------------------

    @Transactional
    public ProductionRunDto createRun(CreateProductionRunRequest req) {
        User currentUser = userService.getCurrentUser();
        ProductionRun run = new ProductionRun();
        run.setRunNumber("PR-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        run.setCreatedAt(OffsetDateTime.now());
        run.setUpdatedAt(OffsetDateTime.now());
        run.setUpdatedBy(currentUser);

        ProductionRunStatus targetStatus = resolveInitialStatus(req);
        run.setStatus(targetStatus);

        applyValidatedRunPlan(run, req, currentUser);

        ProductionRun saved = runRepository.save(run);
        auditService.log("PRODUCTION_RUN", saved.getId(), "PRODUCTION_CREATED",
                saved.getRunNumber() + " for " + saved.getProduct().getName()
                        + (saved.getPackSize() != null ? " (" + saved.getPackSize().getPackLabel() + ")" : "")
                        + " BOM v" + saved.getBomVersionNumber()
                        + " plannedOutput=" + saved.getExpectedOutputQty() + " " + saved.getExpectedOutputUnitCode());
        return toDto(runRepository.findDetailedById(saved.getId()).orElse(saved));
    }

    @Transactional
    public ProductionRunDto updateDraftRun(Long runId, CreateProductionRunRequest req) {
        User currentUser = userService.getCurrentUser();
        ProductionRun locked = runRepository.findWithLockById(runId)
                .orElseThrow(() -> new ResourceNotFoundException("Production run not found: " + runId));

        if (!locked.getStatus().isEditableDraft()) {
            throw new BusinessException("Cannot edit production run after production has started or finalized (status: "
                    + locked.getStatus() + ")");
        }

        ProductionRun run = runRepository.findDetailedById(runId).orElse(locked);
        run.getMaterialIssues().clear();
        runRepository.flush();

        if (req.initialStatus() != null) {
            if (req.initialStatus() != ProductionRunStatus.DRAFT && req.initialStatus() != ProductionRunStatus.PLANNED) {
                throw new BusinessException("Draft run status can only be set to DRAFT or PLANNED");
            }
            run.setStatus(req.initialStatus());
        }
        run.setUpdatedAt(OffsetDateTime.now());
        run.setUpdatedBy(currentUser);
        applyValidatedRunPlan(run, req, currentUser);

        ProductionRun saved = runRepository.save(run);
        auditService.log("PRODUCTION_RUN", saved.getId(), "PRODUCTION_UPDATED",
                saved.getRunNumber() + " updated; plannedOutput=" + saved.getExpectedOutputQty());
        return toDto(runRepository.findDetailedById(saved.getId()).orElse(saved));
    }

    @Transactional(readOnly = true)
    public ProductionAvailabilityDto checkAvailability(Long runId) {
        ProductionRun run = runRepository.findDetailedById(runId)
                .orElseThrow(() -> new ResourceNotFoundException("Production run not found: " + runId));
        return buildAvailability(run, false);
    }

    @Transactional
    public ProductionRunDto startProduction(Long runId) {
        User currentUser = userService.getCurrentUser();
        ProductionRun locked = runRepository.findWithLockById(runId)
                .orElseThrow(() -> new ResourceNotFoundException("Production run not found: " + runId));

        if (!locked.getStatus().isEditableDraft()) {
            throw new BusinessException("Production run cannot be started from status " + locked.getStatus());
        }
        if (stockLedgerRepository.existsBySourceDocTypeAndSourceDocIdAndTransactionType(
                "PRODUCTION_RUN", locked.getId(), StockTransactionType.PRODUCTION_ISSUE)
                || stockLedgerRepository.existsBySourceDocTypeAndSourceDocIdAndTransactionType(
                "PRODUCTION_RUN", locked.getId(), StockTransactionType.PACKAGING_CONSUMPTION)) {
            throw new BusinessException("Duplicate material issue detected for production run " + locked.getRunNumber());
        }

        ProductionRun run = runRepository.findDetailedById(runId).orElse(locked);
        if (run.getMaterialIssues().isEmpty()) {
            throw new BusinessException("Production run has no BOM materials to issue");
        }

        // Lock stock balances in ascending inventoryItemId order to prevent deadlocks
        List<MaterialIssue> sortedMaterials = run.getMaterialIssues().stream()
                .sorted(Comparator.comparing(mi -> mi.getInventoryItem().getId()))
                .toList();

        Integer packetsPerCarton = run.getPackSize() != null
                ? run.getPackSize().getPacketsPerCarton()
                : run.getProduct().getPacketsPerCarton();

        for (MaterialIssue mi : sortedMaterials) {
            InventoryItem item = mi.getInventoryItem();
            if (!item.isActive()) {
                throw new BusinessException("Cannot issue inactive inventory item: " + item.getName());
            }
            StockBalance bal = stockBalanceRepository.findWithLockByInventoryItemId(item.getId())
                    .orElseThrow(() -> new ResourceNotFoundException("Stock balance missing for " + item.getName()));
            BigDecimal requiredBase = unitConversionService.convert(
                    mi.getPlannedQty(), mi.getUnitCode(), item.getUnitCode(), packetsPerCarton);
            if (bal.getQuantityOnHand().compareTo(requiredBase) < 0) {
                throw new InsufficientStockException(item.getName(), bal.getQuantityOnHand(), requiredBase);
            }
        }

        for (MaterialIssue mi : sortedMaterials) {
            InventoryItem item = mi.getInventoryItem();
            StockTransactionType txType = mi.getItemRole() == InventoryItemType.PACKAGING_MATERIAL
                    ? StockTransactionType.PACKAGING_CONSUMPTION
                    : StockTransactionType.PRODUCTION_ISSUE;
            StockConsumptionResult res = inventoryService.consumeStock(
                    item.getId(),
                    mi.getPlannedQty(),
                    mi.getUnitCode(),
                    txType,
                    "PRODUCTION_RUN",
                    run.getId(),
                    run.getRunNumber(),
                    run.getProductionDate(),
                    currentUser,
                    "Material issued on production start for " + run.getRunNumber()
            );
            mi.setIssuedQty(mi.getPlannedQty());
            mi.setActualConsumedQty(BigDecimal.ZERO);
            mi.setWastageQty(BigDecimal.ZERO);
            mi.setReturnedQty(BigDecimal.ZERO);
            mi.setActualBaseQty(BigDecimal.ZERO);
            mi.setUnitCost(res.unitCost());
            mi.setTotalCost(res.totalCost());
            mi.setConfirmed(true);
            mi.setConfirmedAt(OffsetDateTime.now());
        }

        run.setStatus(ProductionRunStatus.IN_PROGRESS);
        run.setStartedAt(OffsetDateTime.now());
        run.setUpdatedAt(OffsetDateTime.now());
        run.setUpdatedBy(currentUser);
        ProductionRun saved = runRepository.save(run);

        auditService.log("PRODUCTION_RUN", saved.getId(), "PRODUCTION_STARTED",
                saved.getRunNumber() + " started for " + saved.getProduct().getName());
        auditService.log("PRODUCTION_RUN", saved.getId(), "PRODUCTION_MATERIAL_ISSUED",
                saved.getRunNumber() + " issued all " + sortedMaterials.size() + " planned BOM materials");
        return toDto(saved);
    }

    @Transactional
    public ProductionRunDto recordActualMaterials(Long runId, RecordActualMaterialsRequest req) {
        User currentUser = userService.getCurrentUser();
        ProductionRun locked = runRepository.findWithLockById(runId)
                .orElseThrow(() -> new ResourceNotFoundException("Production run not found: " + runId));

        if (locked.getStatus().isFinalized() || locked.getStatus() == ProductionRunStatus.CANCELLED) {
            throw new BusinessException("Cannot edit actual materials for finalized or cancelled run (status: "
                    + locked.getStatus() + ")");
        }
        if (locked.getStatus() != ProductionRunStatus.IN_PROGRESS && locked.getStatus() != ProductionRunStatus.MATERIALS_ISSUED) {
            throw new BusinessException("Production must be started before recording actual material consumption");
        }

        ProductionRun run = runRepository.findDetailedById(runId).orElse(locked);
        Map<Long, MaterialIssue> byItemId = run.getMaterialIssues().stream()
                .collect(Collectors.toMap(mi -> mi.getInventoryItem().getId(), Function.identity()));
        Integer packetsPerCarton = run.getPackSize() != null
                ? run.getPackSize().getPacketsPerCarton()
                : run.getProduct().getPacketsPerCarton();

        Set<Long> seen = new HashSet<>();
        record ValidatedActualLine(
                MaterialIssue materialIssue,
                BigDecimal effectiveConsumed,
                BigDecimal wastage,
                BigDecimal returned,
                BigDecimal actualBaseQty,
                String remarks
        ) {}
        List<ValidatedActualLine> validatedLines = new ArrayList<>();

        // Pass 1: Validate every entry and completeness BEFORE mutating any entity
        for (MaterialActualItemRequest itemReq : req.items()) {
            if (!seen.add(itemReq.inventoryItemId())) {
                throw new BusinessException("Duplicate material entry for inventory item ID: " + itemReq.inventoryItemId());
            }
            MaterialIssue mi = byItemId.get(itemReq.inventoryItemId());
            if (mi == null) {
                throw new BusinessException("Material ID " + itemReq.inventoryItemId() + " is not in this run's BOM snapshot");
            }
            if (!mi.isConfirmed()) {
                throw new BusinessException("Material has not been issued to this production run: "
                        + mi.getInventoryItem().getName());
            }

            String entryUnit = (itemReq.unitCode() != null && !itemReq.unitCode().isBlank())
                    ? unitConversionService.requireValidUnit(itemReq.unitCode())
                    : mi.getUnitCode();

            BigDecimal actualConsumed = unitConversionService.convert(
                    itemReq.actualConsumedQty(), entryUnit, mi.getUnitCode(), packetsPerCarton);
            BigDecimal wastage = itemReq.wastageQty() != null
                    ? unitConversionService.convert(itemReq.wastageQty(), entryUnit, mi.getUnitCode(), packetsPerCarton)
                    : BigDecimal.ZERO;
            BigDecimal returned = itemReq.returnedQty() != null
                    ? unitConversionService.convert(itemReq.returnedQty(), entryUnit, mi.getUnitCode(), packetsPerCarton)
                    : BigDecimal.ZERO;

            if (actualConsumed.compareTo(BigDecimal.ZERO) < 0
                    || wastage.compareTo(BigDecimal.ZERO) < 0
                    || returned.compareTo(BigDecimal.ZERO) < 0) {
                throw new BusinessException("Actual consumed, wastage, and returned quantities cannot be negative");
            }
            if (returned.compareTo(mi.getIssuedQty()) > 0) {
                throw new BusinessException("Returned quantity (" + returned + " " + mi.getUnitCode()
                        + ") cannot exceed issued quantity (" + mi.getIssuedQty() + " " + mi.getUnitCode()
                        + ") for " + mi.getInventoryItem().getName());
            }

            // Reconcile actualConsumed + returned against issuedQty cleanly:
            // - If wastage is part of actualConsumed: actualConsumed + returned == issuedQty AND wastage <= actualConsumed
            // - If separate: actualConsumed + wastage + returned == issuedQty -> normalized into totalConsumed = actualConsumed + wastage
            BigDecimal effectiveConsumed = actualConsumed;
            BigDecimal issued = mi.getIssuedQty();
            if (actualConsumed.add(returned).compareTo(issued) == 0) {
                if (wastage.compareTo(actualConsumed) > 0) {
                    throw new BusinessException("Damaged/wasted quantity cannot exceed total consumed quantity when reconciled with issued stock for "
                            + mi.getInventoryItem().getName());
                }
                effectiveConsumed = actualConsumed;
            } else if (actualConsumed.add(wastage).add(returned).compareTo(issued) == 0) {
                effectiveConsumed = actualConsumed.add(wastage);
            } else if (actualConsumed.compareTo(issued) > 0 && returned.compareTo(BigDecimal.ZERO) == 0) {
                if (wastage.compareTo(actualConsumed) > 0) {
                    throw new BusinessException("Damaged/wasted quantity cannot exceed actual consumed quantity for "
                            + mi.getInventoryItem().getName());
                }
                effectiveConsumed = actualConsumed;
            } else {
                throw new BusinessException("Unreconciled material difference for " + mi.getInventoryItem().getName()
                        + ": issued=" + issued + ", consumed=" + actualConsumed
                        + ", wastage=" + wastage + ", returned=" + returned + " (" + mi.getUnitCode() + ")");
            }

            BigDecimal actualBaseQty = unitConversionService.convert(
                    effectiveConsumed, mi.getUnitCode(), mi.getInventoryItem().getUnitCode(), packetsPerCarton);
            String cleanRemarks = itemReq.remarks() != null
                    ? (itemReq.remarks().isBlank() ? null : itemReq.remarks().trim())
                    : mi.getRemarks();

            validatedLines.add(new ValidatedActualLine(mi, effectiveConsumed, wastage, returned, actualBaseQty, cleanRemarks));
        }

        if (seen.size() != byItemId.size()) {
            String missing = run.getMaterialIssues().stream()
                    .filter(mi -> !seen.contains(mi.getInventoryItem().getId()))
                    .map(mi -> mi.getInventoryItem().getName() + " (ID " + mi.getInventoryItem().getId() + ")")
                    .collect(Collectors.joining(", "));
            throw new BusinessException("Actuals must be submitted for every BOM material in the run; missing: " + missing);
        }

        // Pass 2: Apply mutations atomically after full validation
        BigDecimal totalDamagedPkg = BigDecimal.ZERO;
        BigDecimal totalRawWaste = BigDecimal.ZERO;
        BigDecimal totalCartons = BigDecimal.ZERO;

        for (ValidatedActualLine line : validatedLines) {
            MaterialIssue mi = line.materialIssue();
            mi.setActualConsumedQty(line.effectiveConsumed());
            mi.setWastageQty(line.wastage());
            mi.setReturnedQty(line.returned());
            mi.setActualBaseQty(line.actualBaseQty());
            mi.setRemarks(line.remarks());

            if (mi.getItemRole() == InventoryItemType.PACKAGING_MATERIAL) {
                totalDamagedPkg = totalDamagedPkg.add(line.wastage());
                PackagingRule rule = findPackagingRule(run.getBom().getId(), mi.getInventoryItem().getId());
                if (rule == PackagingRule.OUTER_CARTON) {
                    totalCartons = totalCartons.add(line.effectiveConsumed());
                }
            } else {
                totalRawWaste = totalRawWaste.add(line.wastage());
            }
        }

        run.setDamagedPackagingQty(totalDamagedPkg);
        run.setRawMaterialWastageQty(totalRawWaste);
        run.setCartonsUsed(totalCartons);
        run.setActualsRecorded(true);
        run.setUpdatedAt(OffsetDateTime.now());
        run.setUpdatedBy(currentUser);
        varianceService.applyAndCompute(run);

        ProductionRun saved = runRepository.save(run);
        auditService.log("PRODUCTION_RUN", saved.getId(), "PRODUCTION_ACTUALS_RECORDED",
                saved.getRunNumber() + " actuals recorded for " + req.items().size() + " materials");
        return toDto(saved);
    }

    @Transactional
    public ProductionRunDto recordOutput(Long runId, RecordProductionOutputRequest req) {
        User currentUser = userService.getCurrentUser();
        ProductionRun locked = runRepository.findWithLockById(runId)
                .orElseThrow(() -> new ResourceNotFoundException("Production run not found: " + runId));

        if (locked.getStatus().isFinalized() || locked.getStatus() == ProductionRunStatus.CANCELLED) {
            throw new BusinessException("Cannot record output on a finalized or cancelled production run");
        }
        if (locked.getStatus() != ProductionRunStatus.IN_PROGRESS && locked.getStatus() != ProductionRunStatus.MATERIALS_ISSUED) {
            throw new BusinessException("Production must be started before recording output");
        }

        ProductionRun run = runRepository.findDetailedById(runId).orElse(locked);
        BigDecimal goodQty = req.goodOutputQty();
        BigDecimal rejectedQty = req.rejectedOutputQty() != null ? req.rejectedOutputQty() : BigDecimal.ZERO;

        String expectedUnit = run.getExpectedOutputUnitCode() != null
                ? run.getExpectedOutputUnitCode()
                : run.getProduct().getUnitCode();
        String suppliedUnit = (req.unitCode() != null && !req.unitCode().isBlank())
                ? unitConversionService.requireValidUnit(req.unitCode())
                : expectedUnit;
        if (!unitConversionService.areCompatible(suppliedUnit, run.getProduct().getUnitCode())) {
            throw new BusinessException("Output unit " + suppliedUnit + " is incompatible with product unit "
                    + run.getProduct().getUnitCode());
        }
        Integer packetsPerCarton = run.getPackSize() != null
                ? run.getPackSize().getPacketsPerCarton()
                : run.getProduct().getPacketsPerCarton();

        BigDecimal goodInProductUnit = unitConversionService.convert(goodQty, suppliedUnit, run.getProduct().getUnitCode(), packetsPerCarton);
        BigDecimal rejectedInProductUnit = unitConversionService.convert(rejectedQty, suppliedUnit, run.getProduct().getUnitCode(), packetsPerCarton);

        BigDecimal maxPlausible = run.getExpectedOutputQty().multiply(new BigDecimal("1.50"));
        if (goodInProductUnit.add(rejectedInProductUnit).compareTo(maxPlausible) > 0
                && !req.allowYieldOverrun()
                && (req.remarks() == null || req.remarks().isBlank())) {
            throw new BusinessException("Total output exceeds 150% of planned output (" + run.getExpectedOutputQty()
                    + "); provide explicit explanation remarks or allowYieldOverrun=true");
        }

        run.setActualGoodOutput(goodInProductUnit);
        run.setDamagedOutputQty(rejectedInProductUnit);
        if (req.notes() != null && !req.notes().isBlank()) {
            run.setNotes(req.notes().trim());
        }
        run.setUpdatedAt(OffsetDateTime.now());
        run.setUpdatedBy(currentUser);

        List<ProductionOutput> existingOutputs = outputRepository.findByProductionRunIdOrderByRecordedAtAscIdAsc(run.getId());
        ProductionOutput snapshot = existingOutputs.isEmpty() ? new ProductionOutput() : existingOutputs.getLast();
        snapshot.setProductionRun(run);
        snapshot.setProduct(run.getProduct());
        snapshot.setPackSize(run.getPackSize());
        snapshot.setUnitCode(run.getProduct().getUnitCode());
        snapshot.setGoodOutputQty(goodInProductUnit);
        snapshot.setDamagedOutputQty(rejectedInProductUnit);
        snapshot.setRawWastageQty(run.getRawMaterialWastageQty());
        snapshot.setDamagedPouchesQty(run.getDamagedPackagingQty());
        snapshot.setCartonsUsedQty(run.getCartonsUsed());
        snapshot.setRecordedBy(currentUser);
        snapshot.setRecordedAt(OffsetDateTime.now());
        snapshot.setRemarks(req.remarks() != null && !req.remarks().isBlank() ? req.remarks().trim() : null);
        outputRepository.save(snapshot);

        varianceService.applyAndCompute(run);
        ProductionRun saved = runRepository.save(run);

        auditService.log("PRODUCTION_RUN", saved.getId(), "PRODUCTION_OUTPUT_RECORDED",
                saved.getRunNumber() + " good=" + goodInProductUnit + " rejected=" + rejectedInProductUnit
                        + " " + run.getProduct().getUnitCode());
        return toDto(saved);
    }

    @Transactional
    public ProductionRunDto completeProduction(Long runId, CompleteProductionRequest req) {
        User currentUser = userService.getCurrentUser();
        ProductionRun locked = runRepository.findWithLockById(runId)
                .orElseThrow(() -> new ResourceNotFoundException("Production run not found: " + runId));

        if (locked.getStatus().isFinalized()) {
            throw new BusinessException("Production run is already completed: " + locked.getRunNumber());
        }
        if (locked.getStatus() == ProductionRunStatus.CANCELLED) {
            throw new BusinessException("Cancelled production run cannot be completed: " + locked.getRunNumber());
        }
        if (locked.getStatus() != ProductionRunStatus.IN_PROGRESS && locked.getStatus() != ProductionRunStatus.MATERIALS_ISSUED) {
            throw new BusinessException("Production run must be started before completion (status: " + locked.getStatus() + ")");
        }
        if (stockLedgerRepository.existsBySourceDocTypeAndSourceDocIdAndTransactionType(
                "PRODUCTION_RUN", locked.getId(), StockTransactionType.PRODUCTION_OUTPUT)) {
            throw new BusinessException("Duplicate production completion detected for " + locked.getRunNumber());
        }

        ProductionRun run = runRepository.findDetailedById(runId).orElse(locked);
        if (!run.isActualsRecorded()) {
            throw new BusinessException("Actual material consumption must be recorded before completing production");
        }
        if (run.getActualGoodOutput() == null) {
            throw new BusinessException("Production output must be recorded before completing production");
        }

        // Deterministic inventoryItemId lock ordering for returns, extra issues, and FG receipt
        List<MaterialIssue> sortedMaterials = run.getMaterialIssues().stream()
                .sorted(Comparator.comparing(mi -> mi.getInventoryItem().getId()))
                .toList();

        Integer packetsPerCarton = run.getPackSize() != null
                ? run.getPackSize().getPacketsPerCarton()
                : run.getProduct().getPacketsPerCarton();

        BigDecimal totalMaterialValuation = BigDecimal.ZERO;

        for (MaterialIssue mi : sortedMaterials) {
            InventoryItem item = mi.getInventoryItem();
            BigDecimal issued = mi.getIssuedQty();
            BigDecimal actual = mi.getActualConsumedQty();
            BigDecimal returned = mi.getReturnedQty();

            if (actual.compareTo(issued) > 0) {
                BigDecimal extraQty = actual.subtract(issued);
                StockTransactionType txType = mi.getItemRole() == InventoryItemType.PACKAGING_MATERIAL
                        ? StockTransactionType.PACKAGING_CONSUMPTION
                        : StockTransactionType.PRODUCTION_ISSUE;
                StockConsumptionResult extraRes = inventoryService.consumeStock(
                        item.getId(),
                        extraQty,
                        mi.getUnitCode(),
                        txType,
                        "PRODUCTION_RUN",
                        run.getId(),
                        run.getRunNumber(),
                        run.getProductionDate(),
                        currentUser,
                        "Additional material consumed in " + run.getRunNumber()
                );
                BigDecimal newTotalCost = mi.getTotalCost().add(extraRes.totalCost()).setScale(2, RoundingMode.HALF_UP);
                BigDecimal totalConsumedBase = unitConversionService.convert(
                        actual, mi.getUnitCode(), item.getUnitCode(), packetsPerCarton);
                mi.setTotalCost(newTotalCost);
                if (totalConsumedBase.compareTo(BigDecimal.ZERO) > 0) {
                    mi.setUnitCost(newTotalCost.divide(totalConsumedBase, 4, RoundingMode.HALF_UP));
                }
                mi.setIssuedQty(actual);
            } else if (returned.compareTo(BigDecimal.ZERO) > 0) {
                // Convert returned quantity to inventory base unit and value proportionally against exact issued totalCost
                BigDecimal issuedBaseQty = unitConversionService.convert(
                        issued, mi.getUnitCode(), item.getUnitCode(), packetsPerCarton);
                BigDecimal returnedBaseQty = unitConversionService.convert(
                        returned, mi.getUnitCode(), item.getUnitCode(), packetsPerCarton);
                BigDecimal issuedCost = mi.getTotalCost().setScale(2, RoundingMode.HALF_UP);
                BigDecimal returnTotalCost = returnedBaseQty.compareTo(issuedBaseQty) >= 0
                        ? issuedCost
                        : issuedCost.multiply(returnedBaseQty).divide(issuedBaseQty, 2, RoundingMode.HALF_UP);
                if (returnTotalCost.compareTo(issuedCost) > 0) {
                    returnTotalCost = issuedCost;
                }
                inventoryService.recordReceiptWithTotalCost(
                        item.getId(),
                        returnedBaseQty,
                        item.getUnitCode(),
                        returnTotalCost,
                        StockTransactionType.PRODUCTION_RETURN,
                        "PRODUCTION_RUN",
                        run.getId(),
                        run.getRunNumber(),
                        run.getProductionDate(),
                        currentUser,
                        "Unused material returned from " + run.getRunNumber()
                );
                BigDecimal netConsumedCost = issuedCost.subtract(returnTotalCost)
                        .max(BigDecimal.ZERO)
                        .setScale(2, RoundingMode.HALF_UP);
                mi.setTotalCost(netConsumedCost);
                BigDecimal consumedBase = unitConversionService.convert(
                        actual, mi.getUnitCode(), item.getUnitCode(), packetsPerCarton);
                if (consumedBase.compareTo(BigDecimal.ZERO) > 0) {
                    mi.setUnitCost(netConsumedCost.divide(consumedBase, 4, RoundingMode.HALF_UP));
                }
            }
            totalMaterialValuation = totalMaterialValuation.add(mi.getTotalCost());
        }

        // Increase sellable finished-goods inventory for GOOD output only (never rejected output)
        if (run.getActualGoodOutput().compareTo(BigDecimal.ZERO) > 0) {
            Long packSizeId = run.getPackSize() != null ? run.getPackSize().getId() : null;
            InventoryItem fgItem = inventoryItemRepository.resolveFinishedGoodItem(run.getProduct().getId(), packSizeId)
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Finished goods inventory item missing for product: " + run.getProduct().getName()));

            inventoryService.recordReceiptWithTotalCost(
                    fgItem.getId(),
                    run.getActualGoodOutput(),
                    run.getProduct().getUnitCode(),
                    totalMaterialValuation,
                    StockTransactionType.PRODUCTION_OUTPUT,
                    "PRODUCTION_RUN",
                    run.getId(),
                    run.getRunNumber(),
                    run.getProductionDate(),
                    currentUser,
                    "Completed production good output: " + run.getActualGoodOutput().stripTrailingZeros().toPlainString()
                            + " " + run.getProduct().getUnitCode()
                            + (run.getDamagedOutputQty() != null && run.getDamagedOutputQty().compareTo(BigDecimal.ZERO) > 0
                            ? " (rejected=" + run.getDamagedOutputQty().stripTrailingZeros().toPlainString() + " excluded)"
                            : "")
            );
        }

        if (req != null && req.completionNotes() != null && !req.completionNotes().isBlank()) {
            run.setNotes((run.getNotes() != null ? run.getNotes() + " | " : "") + req.completionNotes().trim());
        }
        run.setStatus(ProductionRunStatus.COMPLETED);
        OffsetDateTime now = OffsetDateTime.now();
        run.setCompletedAt(now);
        run.setPostedAt(now);
        run.setPostedBy(currentUser);
        run.setUpdatedAt(now);
        run.setUpdatedBy(currentUser);
        varianceService.applyAndCompute(run);

        ProductionRun saved = runRepository.save(run);
        costingService.calculateOrUpdateForRun(saved);
        auditService.log("PRODUCTION_RUN", saved.getId(), "PRODUCTION_COMPLETED",
                saved.getRunNumber() + " completed: good=" + saved.getActualGoodOutput()
                        + ", yieldVar=" + saved.getYieldVariancePct() + "%");
        return toDto(saved);
    }

    @Transactional
    public ProductionRunDto cancelProduction(Long runId, CancelProductionRequest req) {
        User currentUser = userService.getCurrentUser();
        ProductionRun locked = runRepository.findWithLockById(runId)
                .orElseThrow(() -> new ResourceNotFoundException("Production run not found: " + runId));

        if (locked.getStatus().isFinalized()) {
            throw new BusinessException("Completed production runs cannot be cancelled (" + locked.getRunNumber() + ")");
        }
        if (locked.getStatus() == ProductionRunStatus.CANCELLED) {
            throw new BusinessException("Production run is already cancelled: " + locked.getRunNumber());
        }

        ProductionRun run = runRepository.findDetailedById(runId).orElse(locked);
        String reason = (req != null && req.reason() != null && !req.reason().isBlank())
                ? req.reason().trim()
                : "Cancelled production run";

        if (run.getStatus() == ProductionRunStatus.IN_PROGRESS || run.getStatus() == ProductionRunStatus.MATERIALS_ISSUED) {
            boolean hasRecordedActuals = run.isActualsRecorded()
                    || run.getActualGoodOutput() != null
                    || (run.getDamagedOutputQty() != null && run.getDamagedOutputQty().compareTo(BigDecimal.ZERO) > 0)
                    || (run.getRawMaterialWastageQty() != null && run.getRawMaterialWastageQty().compareTo(BigDecimal.ZERO) > 0)
                    || (run.getDamagedPackagingQty() != null && run.getDamagedPackagingQty().compareTo(BigDecimal.ZERO) > 0)
                    || !outputRepository.findByProductionRunIdOrderByRecordedAtAscIdAsc(run.getId()).isEmpty()
                    || run.getMaterialIssues().stream().anyMatch(mi ->
                            mi.getActualConsumedQty().compareTo(BigDecimal.ZERO) > 0
                            || mi.getWastageQty().compareTo(BigDecimal.ZERO) > 0
                            || mi.getReturnedQty().compareTo(BigDecimal.ZERO) > 0);
            if (hasRecordedActuals) {
                throw new BusinessException("Started production run with recorded actual consumption, wastage, or output cannot be cancelled and reversed through ordinary cancellation ("
                        + run.getRunNumber() + ")");
            }
            if (stockLedgerRepository.existsBySourceDocTypeAndSourceDocIdAndTransactionType(
                    "PRODUCTION_RUN", run.getId(), StockTransactionType.STOCK_REVERSAL)) {
                throw new BusinessException("Duplicate cancellation reversal detected for " + run.getRunNumber());
            }

            Integer packetsPerCarton = run.getPackSize() != null
                    ? run.getPackSize().getPacketsPerCarton()
                    : run.getProduct().getPacketsPerCarton();

            List<MaterialIssue> sortedIssued = run.getMaterialIssues().stream()
                    .filter(mi -> mi.isConfirmed() && mi.getIssuedQty().compareTo(BigDecimal.ZERO) > 0)
                    .sorted(Comparator.comparing(mi -> mi.getInventoryItem().getId()))
                    .toList();

            for (MaterialIssue mi : sortedIssued) {
                InventoryItem item = mi.getInventoryItem();
                BigDecimal issuedBaseQty = unitConversionService.convert(
                        mi.getIssuedQty(), mi.getUnitCode(), item.getUnitCode(), packetsPerCarton);
                inventoryService.recordReceiptWithTotalCost(
                        item.getId(),
                        issuedBaseQty,
                        item.getUnitCode(),
                        mi.getTotalCost(),
                        StockTransactionType.STOCK_REVERSAL,
                        "PRODUCTION_RUN",
                        run.getId(),
                        run.getRunNumber(),
                        LocalDate.now(),
                        currentUser,
                        "Cancelled run material reversal (" + run.getRunNumber() + "): " + reason
                );
                mi.setReturnedQty(mi.getIssuedQty());
            }
        }

        run.setStatus(ProductionRunStatus.CANCELLED);
        run.setNotes((run.getNotes() != null ? run.getNotes() + " | " : "") + "Cancelled: " + reason);
        run.setUpdatedAt(OffsetDateTime.now());
        run.setUpdatedBy(currentUser);

        ProductionRun saved = runRepository.save(run);
        auditService.log("PRODUCTION_RUN", saved.getId(), "PRODUCTION_CANCELLED",
                saved.getRunNumber() + " cancelled by " + currentUser.getUsername() + ": " + reason);
        return toDto(saved);
    }

    @Transactional(readOnly = true)
    public ProductionVarianceDto getVariance(Long runId) {
        ProductionRun run = runRepository.findDetailedById(runId)
                .orElseThrow(() -> new ResourceNotFoundException("Production run not found: " + runId));
        return varianceService.buildVarianceReport(run);
    }

    @Transactional(readOnly = true)
    public List<StockLedgerDto> getRunLedger(Long runId) {
        if (!runRepository.existsById(runId)) {
            throw new ResourceNotFoundException("Production run not found: " + runId);
        }
        return stockLedgerRepository.findBySourceDocOrderByIdAsc("PRODUCTION_RUN", runId).stream()
                .map(StockLedgerDto::from)
                .toList();
    }

    // -------------------------------------------------------------------------
    // Legacy Endpoints (/api/production-runs/** preserved for Phases 1-6 tests)
    // -------------------------------------------------------------------------

    @Transactional
    public ProductionRunDto issueMaterials(Long runId, IssueMaterialsRequest req) {
        User currentUser = userService.getCurrentUser();
        ProductionRun locked = runRepository.findWithLockById(runId)
                .orElseThrow(() -> new ResourceNotFoundException("Production run not found: " + runId));

        if (locked.getStatus().isFinalized() || locked.getStatus() == ProductionRunStatus.CANCELLED) {
            throw new BusinessException("Cannot issue materials to a finalized or cancelled production run");
        }
        if (locked.getStatus() == ProductionRunStatus.IN_PROGRESS || locked.getStatus() == ProductionRunStatus.PLANNED) {
            throw new BusinessException("Phase 7 production runs must use /start, /materials/actual, /output, and /complete rather than legacy issue-materials");
        }

        ProductionRun run = runRepository.findDetailedById(runId).orElse(locked);
        Map<Long, MaterialIssue> issuesByItemId = run.getMaterialIssues().stream()
                .collect(Collectors.toMap(mi -> mi.getInventoryItem().getId(), Function.identity()));

        BigDecimal tolerance = appProperties.getFactory().getVarianceTolerancePct();
        boolean anyAlert = run.isConsumptionAlert();

        List<MaterialIssueItemRequest> sortedItems = req.items().stream()
                .sorted(Comparator.comparing(MaterialIssueItemRequest::inventoryItemId))
                .toList();

        for (MaterialIssueItemRequest itemReq : sortedItems) {
            MaterialIssue mi = issuesByItemId.get(itemReq.inventoryItemId());
            if (mi == null) {
                throw new BusinessException("Item " + itemReq.inventoryItemId() + " is not in the BOM for this run");
            }
            if (mi.isConfirmed()) {
                throw new BusinessException("Material already issued for " + mi.getInventoryItem().getName());
            }

            String unit = (itemReq.unitCode() != null && !itemReq.unitCode().isBlank())
                    ? itemReq.unitCode().trim().toLowerCase()
                    : mi.getUnitCode();

            BigDecimal issuedInBomUnit = unitConversionService.convert(itemReq.issuedQty(), unit, mi.getUnitCode());
            BigDecimal wastageInBomUnit = itemReq.wastageQty() != null
                    ? unitConversionService.convert(itemReq.wastageQty(), unit, mi.getUnitCode())
                    : BigDecimal.ZERO;

            StockConsumptionResult result = inventoryService.consumeStock(
                    mi.getInventoryItem().getId(),
                    issuedInBomUnit,
                    mi.getUnitCode(),
                    mi.getItemRole() == InventoryItemType.PACKAGING_MATERIAL
                            ? StockTransactionType.PACKAGING_CONSUMPTION
                            : StockTransactionType.PRODUCTION_ISSUE,
                    "PRODUCTION_RUN",
                    run.getId(),
                    run.getRunNumber(),
                    run.getProductionDate(),
                    currentUser,
                    "Issued to production run " + run.getRunNumber()
            );

            mi.setIssuedQty(issuedInBomUnit);
            mi.setActualConsumedQty(issuedInBomUnit);
            mi.setWastageQty(wastageInBomUnit);
            mi.setActualBaseQty(result.quantityConsumed());
            mi.setUnitCost(result.unitCost());
            mi.setTotalCost(result.totalCost());
            applyLegacyConsumptionVariance(mi, tolerance);
            mi.setConfirmed(true);
            mi.setConfirmedAt(OffsetDateTime.now());

            if (mi.isVarianceFlagged()) {
                anyAlert = true;
            }
        }

        run.setConsumptionAlert(anyAlert);
        if (run.getStatus().isEditableDraft()) {
            run.setStatus(ProductionRunStatus.MATERIALS_ISSUED);
            if (run.getStartedAt() == null) {
                run.setStartedAt(OffsetDateTime.now());
            }
        }
        run.setUpdatedAt(OffsetDateTime.now());
        run.setUpdatedBy(currentUser);
        ProductionRun saved = runRepository.save(run);

        auditService.log("PRODUCTION_RUN", saved.getId(), "PRODUCTION_MATERIAL_ISSUED",
                saved.getRunNumber() + " materials issued; consumptionAlert=" + saved.isConsumptionAlert());
        return toDto(saved);
    }

    @Transactional
    public ProductionRunDto recordOutputAndPost(Long runId, RecordOutputRequest req) {
        User currentUser = userService.getCurrentUser();
        ProductionRun locked = runRepository.findWithLockById(runId)
                .orElseThrow(() -> new ResourceNotFoundException("Production run not found: " + runId));

        if (locked.getStatus().isFinalized()) {
            throw new BusinessException("Production run is already posted: " + locked.getRunNumber());
        }
        if (locked.getStatus() == ProductionRunStatus.CANCELLED) {
            throw new BusinessException("Cancelled production run cannot be posted: " + locked.getRunNumber());
        }
        if (locked.getStatus() == ProductionRunStatus.IN_PROGRESS
                || locked.getStatus() == ProductionRunStatus.PLANNED
                || locked.isActualsRecorded()) {
            throw new BusinessException("Phase 7 production runs cannot bypass actuals and completion validation via legacy record-output; use /complete");
        }
        if (stockLedgerRepository.existsBySourceDocTypeAndSourceDocIdAndTransactionType(
                "PRODUCTION_RUN", locked.getId(), StockTransactionType.PRODUCTION_OUTPUT)) {
            throw new BusinessException("Duplicate production output detected for " + locked.getRunNumber());
        }

        ProductionRun run = runRepository.findDetailedById(runId).orElse(locked);
        boolean unissuedRaw = run.getMaterialIssues().stream()
                .anyMatch(mi -> mi.getItemRole() == InventoryItemType.RAW_MATERIAL && !mi.isConfirmed());
        if (unissuedRaw) {
            throw new BusinessException("All planned raw materials must be issued before posting production output");
        }

        BigDecimal goodQty = req.goodOutputQty();
        BigDecimal damagedOutput = req.damagedOutputQty() != null ? req.damagedOutputQty() : BigDecimal.ZERO;
        BigDecimal rawWastage = req.rawMaterialWastageQty() != null ? req.rawMaterialWastageQty() : BigDecimal.ZERO;
        BigDecimal legacyDamagedPouches = req.damagedPouchesQty() != null ? req.damagedPouchesQty() : BigDecimal.ZERO;
        BigDecimal legacyCartonsUsed = req.cartonsUsed() != null ? req.cartonsUsed() : BigDecimal.ZERO;
        BigDecimal tolerance = appProperties.getFactory().getVarianceTolerancePct();
        boolean anyConsumptionAlert = run.isConsumptionAlert();

        BillOfMaterials bomWithItems = bomRepository.findDetailedById(run.getBom().getId())
                .orElse(run.getBom());
        Map<Long, BomItem> bomItemsByItemId = bomWithItems.getItems().stream()
                .collect(Collectors.toMap(bi -> bi.getInventoryItem().getId(), Function.identity()));

        Map<Long, PackagingUsageRequest> explicitUsages = (req.packagingUsages() != null)
                ? req.packagingUsages().stream().collect(Collectors.toMap(PackagingUsageRequest::inventoryItemId, Function.identity()))
                : Collections.emptyMap();

        BigDecimal totalDamagedPackagingRecorded = BigDecimal.ZERO;
        BigDecimal totalOuterCartonsRecorded = BigDecimal.ZERO;

        List<MaterialIssue> sortedPkg = run.getMaterialIssues().stream()
                .filter(mi -> mi.getItemRole() == InventoryItemType.PACKAGING_MATERIAL && !mi.isConfirmed())
                .sorted(Comparator.comparing(mi -> mi.getInventoryItem().getId()))
                .toList();

        for (MaterialIssue mi : sortedPkg) {
            InventoryItem item = mi.getInventoryItem();
            BomItem bomItem = bomItemsByItemId.get(item.getId());
            PackagingRule rule = determinePackagingRule(req, item.getId(), bomItem);
            PackagingUsageRequest override = explicitUsages.get(item.getId());

            BigDecimal usedQty;
            BigDecimal damagedQty;

            if (override != null) {
                String unit = (override.unitCode() != null && !override.unitCode().isBlank())
                        ? override.unitCode().trim().toLowerCase()
                        : mi.getUnitCode();
                usedQty = unitConversionService.convert(override.usedQty(), unit, mi.getUnitCode());
                damagedQty = override.damagedQty() != null
                        ? unitConversionService.convert(override.damagedQty(), unit, mi.getUnitCode())
                        : BigDecimal.ZERO;
            } else {
                BigDecimal ratioPerExpectedUnit = run.getExpectedOutputQty().compareTo(BigDecimal.ZERO) > 0
                        ? mi.getPlannedQty().divide(run.getExpectedOutputQty(), 6, RoundingMode.HALF_UP)
                        : BigDecimal.ONE;

                switch (rule) {
                    case UNIT_PACK -> {
                        usedQty = goodQty.multiply(ratioPerExpectedUnit).setScale(4, RoundingMode.HALF_UP);
                        damagedQty = legacyDamagedPouches;
                    }
                    case OUTER_CARTON -> {
                        if (legacyCartonsUsed.compareTo(BigDecimal.ZERO) > 0) {
                            usedQty = legacyCartonsUsed;
                        } else {
                            BigDecimal unitsPerContainer = mi.getPlannedQty().compareTo(BigDecimal.ZERO) > 0
                                    ? run.getExpectedOutputQty().divide(mi.getPlannedQty(), 6, RoundingMode.HALF_UP)
                                    : BigDecimal.valueOf(Math.max(1, run.getProduct().getPacketsPerCarton()));
                            usedQty = goodQty.divide(unitsPerContainer, 0, RoundingMode.CEILING);
                        }
                        damagedQty = BigDecimal.ZERO;
                    }
                    default -> {
                        usedQty = goodQty.multiply(ratioPerExpectedUnit).setScale(4, RoundingMode.HALF_UP);
                        damagedQty = BigDecimal.ZERO;
                    }
                }
            }

            BigDecimal totalPkgQty = BigDecimal.ZERO;
            BigDecimal totalPkgCost = BigDecimal.ZERO;
            BigDecimal lastUnitCost = BigDecimal.ZERO;

            if (usedQty.compareTo(BigDecimal.ZERO) > 0) {
                StockConsumptionResult consumeRes = inventoryService.consumeStock(
                        item.getId(),
                        usedQty,
                        mi.getUnitCode(),
                        StockTransactionType.PACKAGING_CONSUMPTION,
                        "PRODUCTION_RUN",
                        run.getId(),
                        run.getRunNumber(),
                        run.getProductionDate(),
                        currentUser,
                        "Packaging consumed in " + run.getRunNumber()
                );
                totalPkgQty = totalPkgQty.add(usedQty);
                totalPkgCost = totalPkgCost.add(consumeRes.totalCost());
                lastUnitCost = consumeRes.unitCost();
            }

            if (damagedQty.compareTo(BigDecimal.ZERO) > 0) {
                StockConsumptionResult wasteRes = inventoryService.consumeStock(
                        item.getId(),
                        damagedQty,
                        mi.getUnitCode(),
                        StockTransactionType.PACKAGING_WASTAGE,
                        "PRODUCTION_RUN",
                        run.getId(),
                        run.getRunNumber(),
                        run.getProductionDate(),
                        currentUser,
                        "Damaged packaging wastage in " + run.getRunNumber()
                );
                totalPkgQty = totalPkgQty.add(damagedQty);
                totalPkgCost = totalPkgCost.add(wasteRes.totalCost());
                if (lastUnitCost.compareTo(BigDecimal.ZERO) == 0) {
                    lastUnitCost = wasteRes.unitCost();
                }
            }

            mi.setIssuedQty(totalPkgQty);
            mi.setActualConsumedQty(totalPkgQty);
            mi.setWastageQty(damagedQty);
            mi.setActualBaseQty(totalPkgQty);
            mi.setUnitCost(lastUnitCost);
            mi.setTotalCost(totalPkgCost.setScale(2, RoundingMode.HALF_UP));
            applyLegacyConsumptionVariance(mi, tolerance);
            mi.setConfirmed(true);
            mi.setConfirmedAt(OffsetDateTime.now());

            totalDamagedPackagingRecorded = totalDamagedPackagingRecorded.add(damagedQty);
            if (rule == PackagingRule.OUTER_CARTON) {
                totalOuterCartonsRecorded = totalOuterCartonsRecorded.add(usedQty);
            }
            if (mi.isVarianceFlagged()) {
                anyConsumptionAlert = true;
            }
        }

        BigDecimal yieldVarPct = goodQty.subtract(run.getExpectedOutputQty())
                .multiply(new BigDecimal("100"))
                .divide(run.getExpectedOutputQty(), 2, RoundingMode.HALF_UP);
        boolean yieldAlert = yieldVarPct.abs().compareTo(tolerance) > 0;

        run.setActualGoodOutput(goodQty);
        run.setDamagedOutputQty(damagedOutput);
        run.setRawMaterialWastageQty(rawWastage);
        run.setDamagedPackagingQty(totalDamagedPackagingRecorded);
        run.setCartonsUsed(totalOuterCartonsRecorded.compareTo(BigDecimal.ZERO) > 0 ? totalOuterCartonsRecorded : legacyCartonsUsed);
        run.setYieldVariancePct(yieldVarPct);
        run.setYieldAlert(yieldAlert);
        run.setConsumptionAlert(anyConsumptionAlert);
        run.setActualsRecorded(true);
        run.setStatus(ProductionRunStatus.POSTED);
        OffsetDateTime now = OffsetDateTime.now();
        run.setCompletedAt(now);
        run.setPostedAt(now);
        run.setPostedBy(currentUser);
        run.setUpdatedAt(now);
        run.setUpdatedBy(currentUser);

        ProductionOutput output = new ProductionOutput();
        output.setProductionRun(run);
        output.setProduct(run.getProduct());
        output.setPackSize(run.getPackSize());
        output.setUnitCode(run.getProduct().getUnitCode());
        output.setGoodOutputQty(goodQty);
        output.setDamagedOutputQty(damagedOutput);
        output.setRawWastageQty(rawWastage);
        output.setDamagedPouchesQty(run.getDamagedPackagingQty());
        output.setCartonsUsedQty(run.getCartonsUsed());
        output.setRecordedBy(currentUser);
        output.setRemarks(req.remarks());
        run.getOutputs().add(output);

        ProductionRun saved = runRepository.save(run);

        var costingRecord = costingService.calculateOrUpdateForRun(saved);

        Long packSizeId = saved.getPackSize() != null ? saved.getPackSize().getId() : null;
        InventoryItem fgItem = inventoryItemRepository.resolveFinishedGoodItem(saved.getProduct().getId(), packSizeId)
                .orElseThrow(() -> new ResourceNotFoundException("Finished goods inventory item missing for product: " + saved.getProduct().getName()));

        inventoryService.recordReceipt(
                fgItem.getId(),
                goodQty,
                saved.getProduct().getUnitCode(),
                costingRecord.getCostPerPacket(),
                StockTransactionType.PRODUCTION_OUTPUT,
                "PRODUCTION_RUN",
                saved.getId(),
                saved.getRunNumber(),
                saved.getProductionDate(),
                currentUser,
                "Production output posted: " + goodQty.stripTrailingZeros().toPlainString() + " packets"
        );

        auditService.log("PRODUCTION_RUN", saved.getId(), "PRODUCTION_COMPLETED",
                saved.getRunNumber() + " good=" + goodQty + " yieldVar=" + yieldVarPct + "%");
        return toDto(saved);
    }

    @Transactional
    public ProductionRunDto addExpense(Long runId, AddExpenseRequest req) {
        User currentUser = userService.getCurrentUser();
        ProductionRun run = runRepository.findDetailedById(runId)
                .orElseThrow(() -> new ResourceNotFoundException("Production run not found: " + runId));

        if (costingService.isFinalized(run.getId())) {
            throw new BusinessException("Cannot add expenses because costing for run " + run.getRunNumber() + " is FINALIZED and locked");
        }

        String type = req.expenseType().trim().toUpperCase();
        if (!List.of("LABOUR", "GAS_POWER", "OTHER").contains(type)) {
            throw new BusinessException("Expense type must be LABOUR, GAS_POWER, or OTHER");
        }

        ProductionExpense exp = new ProductionExpense();
        exp.setProductionRun(run);
        exp.setExpenseType(type);
        exp.setDescription(req.description().trim());
        exp.setAmount(req.amount().setScale(2, RoundingMode.HALF_UP));
        exp.setRecordedBy(currentUser);
        expenseRepository.save(exp);
        run.getExpenses().add(exp);

        if (run.getStatus() == ProductionRunStatus.POSTED || run.getStatus() == ProductionRunStatus.COMPLETED) {
            costingService.calculateOrUpdateForRun(run);
        }

        auditService.log("PRODUCTION_RUN", run.getId(), "EXPENSE_ADDED",
                run.getRunNumber() + " " + type + " ₹" + exp.getAmount());
        return toDto(run);
    }

    // -------------------------------------------------------------------------
    // Queries & Filters
    // -------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<ProductionRunDto> list(LocalDate fromDate, LocalDate toDate) {
        return list(fromDate, toDate, null, null, null, null, null);
    }

    @Transactional(readOnly = true)
    public List<ProductionRunDto> list(
            LocalDate fromDate,
            LocalDate toDate,
            Long productId,
            Long packSizeId,
            Long supervisorId,
            ProductionRunStatus status,
            String search
    ) {
        LocalDate from = fromDate != null ? fromDate : LocalDate.of(1900, 1, 1);
        LocalDate to = toDate != null ? toDate : LocalDate.of(2999, 12, 31);
        String q = (search != null && !search.isBlank()) ? search.trim().toLowerCase() : null;

        return runRepository.findDetailedBetweenDates(from, to).stream()
                .filter(r -> productId == null || r.getProduct().getId().equals(productId))
                .filter(r -> packSizeId == null || (r.getPackSize() != null && r.getPackSize().getId().equals(packSizeId)))
                .filter(r -> supervisorId == null || r.getSupervisor().getId().equals(supervisorId))
                .filter(r -> status == null || r.getStatus() == status)
                .filter(r -> q == null
                        || r.getRunNumber().toLowerCase().contains(q)
                        || r.getProduct().getName().toLowerCase().contains(q)
                        || r.getSupervisor().getFullName().toLowerCase().contains(q))
                .map(this::toDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public ProductionRunDto get(Long id) {
        ProductionRun run = runRepository.findDetailedById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Production run not found: " + id));
        return toDto(run);
    }

    // -------------------------------------------------------------------------
    // Internal Helpers
    // -------------------------------------------------------------------------

    private ProductionRunStatus resolveInitialStatus(CreateProductionRunRequest req) {
        if (req.initialStatus() == null) {
            return req.plannedOutputQty() != null ? ProductionRunStatus.PLANNED : ProductionRunStatus.DRAFT;
        }
        if (req.initialStatus() != ProductionRunStatus.DRAFT && req.initialStatus() != ProductionRunStatus.PLANNED) {
            throw new BusinessException("New production run must start in DRAFT or PLANNED status");
        }
        return req.initialStatus();
    }

    private void applyValidatedRunPlan(ProductionRun run, CreateProductionRunRequest req, User currentUser) {
        Product product = productRepository.findById(req.productId())
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + req.productId()));
        if (!product.isActive()) {
            throw new BusinessException("Cannot create production run for inactive product: " + product.getName());
        }
        if (product.getProductType() != ProductType.FINISHED_GOOD) {
            throw new BusinessException("Production runs can only manufacture FINISHED_GOOD products");
        }

        ProductPackSize packSize = null;
        if (req.packSizeId() != null) {
            packSize = packSizeRepository.findById(req.packSizeId())
                    .orElseThrow(() -> new ResourceNotFoundException("Pack size not found: " + req.packSizeId()));
            if (!packSize.getProduct().getId().equals(product.getId())) {
                throw new BusinessException("Selected pack size does not belong to selected product");
            }
            if (!packSize.isActive()) {
                throw new BusinessException("Selected pack size is inactive: " + packSize.getPackLabel());
            }
        }

        BillOfMaterials bom;
        if (req.bomId() != null) {
            bom = bomRepository.findDetailedById(req.bomId())
                    .orElseThrow(() -> new ResourceNotFoundException("BOM not found: " + req.bomId()));
        } else if (packSize != null) {
            bom = bomRepository.findActiveByProductAndPack(product.getId(), packSize.getId()).stream()
                    .findFirst()
                    .or(() -> bomRepository.findActiveByProductAndPack(product.getId(), null).stream().findFirst())
                    .or(() -> bomRepository.findFirstByProductIdAndActiveTrueOrderByVersionNumberDesc(product.getId()))
                    .flatMap(b -> bomRepository.findDetailedById(b.getId()))
                    .orElseThrow(() -> new BusinessException("No active BOM found for product: " + product.getName()));
        } else {
            bom = bomRepository.findFirstByProductIdAndActiveTrueOrderByVersionNumberDesc(product.getId())
                    .flatMap(b -> bomRepository.findDetailedById(b.getId()))
                    .orElseThrow(() -> new BusinessException("No active BOM found for product: " + product.getName()));
        }

        if (!bom.getProduct().getId().equals(product.getId())) {
            throw new BusinessException("Selected BOM does not belong to selected product");
        }
        if (bom.getStatus() != BomStatus.ACTIVE || !bom.isActive()) {
            throw new BusinessException("Only ACTIVE BOM versions can be used to create a production run (BOM status: "
                    + bom.getStatus() + ")");
        }
        if (bom.getItems().isEmpty()) {
            throw new BusinessException("Selected BOM has no components");
        }

        if (bom.getPackSize() != null) {
            if (packSize != null && !bom.getPackSize().getId().equals(packSize.getId())) {
                throw new BusinessException("Selected BOM is scoped to pack size "
                        + bom.getPackSize().getPackLabel() + " and does not match selected pack size " + packSize.getPackLabel());
            }
            if (packSize == null) {
                packSize = bom.getPackSize();
            }
        }

        User supervisor = currentUser;
        if (req.supervisorId() != null) {
            supervisor = userRepository.findById(req.supervisorId())
                    .orElseThrow(() -> new ResourceNotFoundException("Supervisor user not found: " + req.supervisorId()));
            if (!supervisor.isActive() || supervisor.isAccountLocked()) {
                throw new BusinessException("Selected supervisor account is inactive or locked");
            }
        }

        if (req.plannedOutputQty() == null && req.batchSize() == null) {
            throw new BusinessException("Either plannedOutputQty or batchSize must be provided");
        }

        BigDecimal packScaleFactor = BigDecimal.ONE;
        if (packSize != null && product.getPackWeightGrams() != null
                && product.getPackWeightGrams().compareTo(BigDecimal.ZERO) > 0
                && packSize.getNetWeightGrams().compareTo(BigDecimal.ZERO) > 0
                && (bom.getPackSize() == null || !bom.getPackSize().getId().equals(packSize.getId()))) {
            packScaleFactor = product.getPackWeightGrams()
                    .divide(packSize.getNetWeightGrams(), 6, RoundingMode.HALF_UP);
        }

        BigDecimal expectedOutput;
        BigDecimal effectiveBatchSize;
        if (req.plannedOutputQty() != null) {
            if (req.plannedOutputQty().compareTo(BigDecimal.ZERO) <= 0) {
                throw new BusinessException("Planned output quantity must be greater than zero");
            }
            expectedOutput = req.plannedOutputQty().setScale(4, RoundingMode.HALF_UP);
            effectiveBatchSize = bom.getBatchSize()
                    .multiply(expectedOutput)
                    .divide(bom.getExpectedOutputQty().multiply(packScaleFactor), 4, RoundingMode.HALF_UP);
        } else {
            effectiveBatchSize = req.batchSize();
            BigDecimal baseExpectedOutput = bomService.scaleQuantity(bom.getExpectedOutputQty(), bom.getBatchSize(), effectiveBatchSize);
            expectedOutput = baseExpectedOutput.multiply(packScaleFactor).setScale(4, RoundingMode.HALF_UP);
        }

        Integer packetsPerCarton = packSize != null ? packSize.getPacketsPerCarton() : product.getPacketsPerCarton();

        run.setProduct(product);
        run.setBom(bom);
        run.setBomVersionNumber(bom.getVersionNumber());
        run.setPackSize(packSize);
        run.setBatchSize(effectiveBatchSize);
        run.setProductionDate(req.productionDate() != null ? req.productionDate() : LocalDate.now());
        run.setPlannedStartAt(req.plannedStartAt());
        run.setExpectedOutputQty(expectedOutput);
        run.setExpectedOutputUnitCode(bom.getOutputUnitCode());
        run.setSupervisor(supervisor);
        run.setNotes(req.notes() != null && !req.notes().isBlank() ? req.notes().trim() : null);

        for (BomItem bi : bom.getItems()) {
            BigDecimal plannedQty;
            if (req.plannedOutputQty() != null && packScaleFactor.compareTo(BigDecimal.ONE) == 0) {
                plannedQty = bi.getStandardQty()
                        .multiply(expectedOutput)
                        .divide(bom.getExpectedOutputQty(), 4, RoundingMode.HALF_UP);
            } else {
                plannedQty = bomService.scaleQuantity(bi.getStandardQty(), bom.getBatchSize(), effectiveBatchSize);
                if (bi.getItemRole() == InventoryItemType.PACKAGING_MATERIAL
                        && packScaleFactor.compareTo(BigDecimal.ONE) != 0) {
                    plannedQty = plannedQty.multiply(packScaleFactor).setScale(4, RoundingMode.HALF_UP);
                }
            }
            BigDecimal plannedBaseQty = unitConversionService.convert(
                    plannedQty, bi.getUnitCode(), bi.getInventoryItem().getUnitCode(), packetsPerCarton);

            MaterialIssue mi = new MaterialIssue();
            mi.setProductionRun(run);
            mi.setInventoryItem(bi.getInventoryItem());
            mi.setBomItem(bi);
            mi.setMaterialNameSnapshot(bi.getInventoryItem().getName());
            mi.setItemRole(bi.getItemRole());
            mi.setPlannedQty(plannedQty);
            mi.setPlannedBaseQty(plannedBaseQty);
            mi.setUnitCode(bi.getUnitCode());
            run.getMaterialIssues().add(mi);
        }
    }

    private ProductionAvailabilityDto buildAvailability(ProductionRun run, boolean withLocks) {
        Integer packetsPerCarton = run.getPackSize() != null
                ? run.getPackSize().getPacketsPerCarton()
                : run.getProduct().getPacketsPerCarton();

        List<MaterialAvailabilityDto> lines = new ArrayList<>();
        boolean allOk = true;

        for (MaterialIssue mi : run.getMaterialIssues()) {
            InventoryItem item = mi.getInventoryItem();
            BigDecimal requiredBase = mi.getPlannedBaseQty() != null
                    ? mi.getPlannedBaseQty()
                    : unitConversionService.convert(mi.getPlannedQty(), mi.getUnitCode(), item.getUnitCode(), packetsPerCarton);
            BigDecimal availableBase = (withLocks
                    ? stockBalanceRepository.findWithLockByInventoryItemId(item.getId())
                    : stockBalanceRepository.findById(item.getId()))
                    .map(StockBalance::getQuantityOnHand)
                    .orElse(BigDecimal.ZERO);

            BigDecimal shortageBase = requiredBase.subtract(availableBase).max(BigDecimal.ZERO);
            BigDecimal availablePlannedUnit = unitConversionService.convert(
                    availableBase, item.getUnitCode(), mi.getUnitCode(), packetsPerCarton);
            BigDecimal shortagePlannedUnit = mi.getPlannedQty().subtract(availablePlannedUnit).max(BigDecimal.ZERO);
            boolean ok = availableBase.compareTo(requiredBase) >= 0 && item.isActive();
            if (!ok) {
                allOk = false;
            }

            lines.add(new MaterialAvailabilityDto(
                    item.getId(),
                    item.getCode(),
                    mi.getMaterialNameSnapshot() != null ? mi.getMaterialNameSnapshot() : item.getName(),
                    mi.getItemRole(),
                    mi.getPlannedQty(),
                    mi.getUnitCode(),
                    requiredBase,
                    item.getUnitCode(),
                    availableBase,
                    shortageBase,
                    availablePlannedUnit,
                    shortagePlannedUnit,
                    ok
            ));
        }

        return new ProductionAvailabilityDto(
                run.getId(),
                run.getRunNumber(),
                run.getExpectedOutputQty(),
                run.getExpectedOutputUnitCode() != null ? run.getExpectedOutputUnitCode() : run.getProduct().getUnitCode(),
                allOk,
                lines
        );
    }

    private PackagingRule findPackagingRule(Long bomId, Long inventoryItemId) {
        return bomRepository.findDetailedById(bomId)
                .map(b -> b.getItems().stream()
                        .filter(bi -> bi.getInventoryItem().getId().equals(inventoryItemId))
                        .map(BomItem::getPackagingRule)
                        .findFirst()
                        .orElse(PackagingRule.BOM_PROPORTIONAL))
                .orElse(PackagingRule.BOM_PROPORTIONAL);
    }

    private PackagingRule determinePackagingRule(RecordOutputRequest req, Long itemId, BomItem bomItem) {
        if (req.cartonInventoryItemId() != null && req.cartonInventoryItemId().equals(itemId)) {
            return PackagingRule.OUTER_CARTON;
        }
        if (req.pouchInventoryItemId() != null && req.pouchInventoryItemId().equals(itemId)) {
            return PackagingRule.UNIT_PACK;
        }
        return bomItem != null ? bomItem.getPackagingRule() : PackagingRule.BOM_PROPORTIONAL;
    }

    private void applyLegacyConsumptionVariance(MaterialIssue mi, BigDecimal tolerancePct) {
        BigDecimal planned = mi.getPlannedQty();
        BigDecimal diff = mi.getIssuedQty().subtract(planned).setScale(4, RoundingMode.HALF_UP);
        BigDecimal pct = planned.compareTo(BigDecimal.ZERO) > 0
                ? diff.multiply(new BigDecimal("100")).divide(planned, 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;
        mi.setVarianceQty(diff);
        mi.setVariancePct(pct);
        if (mi.getItemRole() == InventoryItemType.PACKAGING_MATERIAL) {
            mi.setVarianceFlagged(pct.compareTo(tolerancePct) > 0);
        } else {
            mi.setVarianceFlagged(pct.abs().compareTo(tolerancePct) > 0);
        }
    }

    private ProductionRunDto toDto(ProductionRun run) {
        BillOfMaterials bom = bomRepository.findDetailedById(run.getBom().getId()).orElse(run.getBom());
        Map<Long, PackagingRule> rulesByItemId = bom.getItems().stream()
                .collect(Collectors.toMap(bi -> bi.getInventoryItem().getId(), BomItem::getPackagingRule, (a, b) -> a));

        List<MaterialIssueDto> issueDtos = run.getMaterialIssues().stream().map(mi -> {
            BigDecimal available = stockBalanceRepository.findById(mi.getInventoryItem().getId())
                    .map(StockBalance::getQuantityOnHand)
                    .orElse(BigDecimal.ZERO);
            return new MaterialIssueDto(
                    mi.getId(),
                    mi.getInventoryItem().getId(),
                    mi.getInventoryItem().getCode(),
                    mi.getMaterialNameSnapshot() != null ? mi.getMaterialNameSnapshot() : mi.getInventoryItem().getName(),
                    mi.getItemRole(),
                    rulesByItemId.getOrDefault(mi.getInventoryItem().getId(), PackagingRule.BOM_PROPORTIONAL),
                    mi.getPlannedQty(),
                    mi.getPlannedBaseQty() != null ? mi.getPlannedBaseQty() : mi.getPlannedQty(),
                    mi.getInventoryItem().getUnitCode(),
                    mi.getIssuedQty(),
                    mi.getActualConsumedQty(),
                    mi.getWastageQty(),
                    mi.getReturnedQty(),
                    mi.getActualBaseQty(),
                    mi.getUnitCode(),
                    available,
                    mi.getVarianceQty(),
                    mi.getVariancePct(),
                    mi.isVarianceFlagged(),
                    mi.getUnitCost(),
                    mi.getTotalCost(),
                    mi.isConfirmed(),
                    mi.getRemarks()
            );
        }).toList();

        List<ProductionOutputSnapshotDto> outputDtos = outputRepository.findByProductionRunIdOrderByRecordedAtAscIdAsc(run.getId())
                .stream()
                .map(o -> new ProductionOutputSnapshotDto(
                        o.getId(),
                        o.getProduct() != null ? o.getProduct().getId() : run.getProduct().getId(),
                        o.getPackSize() != null ? o.getPackSize().getId() : (run.getPackSize() != null ? run.getPackSize().getId() : null),
                        o.getUnitCode() != null ? o.getUnitCode() : run.getProduct().getUnitCode(),
                        o.getGoodOutputQty(),
                        o.getDamagedOutputQty(),
                        o.getRecordedAt(),
                        o.getRecordedBy() != null ? o.getRecordedBy().getUsername() : "SYSTEM",
                        o.getRemarks()
                ))
                .toList();

        List<ProductionExpenseDto> expenseDtos = expenseRepository.findByProductionRunIdOrderByRecordedAtAsc(run.getId())
                .stream().map(ProductionExpenseDto::from).toList();

        CostingService.CostingDto costingDto = costingService.getByRunId(run.getId());

        return new ProductionRunDto(
                run.getId(),
                run.getRunNumber(),
                run.getProduct().getId(),
                run.getProduct().getName(),
                run.getPackSize() != null ? run.getPackSize().getId() : null,
                run.getPackSize() != null ? run.getPackSize().getPackLabel() : null,
                bom.getId(),
                bom.getBomCode(),
                run.getBomVersionNumber() != null ? run.getBomVersionNumber() : bom.getVersionNumber(),
                run.getBatchSize(),
                run.getProductionDate(),
                run.getPlannedStartAt(),
                run.getStartedAt(),
                run.getCompletedAt(),
                run.getExpectedOutputQty(),
                run.getExpectedOutputUnitCode() != null ? run.getExpectedOutputUnitCode() : bom.getOutputUnitCode(),
                run.getActualGoodOutput(),
                run.getDamagedOutputQty(),
                run.getRawMaterialWastageQty(),
                run.getDamagedPackagingQty(),
                run.getCartonsUsed(),
                run.getYieldVariancePct(),
                run.isYieldAlert(),
                run.isConsumptionAlert(),
                run.isActualsRecorded(),
                run.getStatus(),
                run.getSupervisor().getId(),
                run.getSupervisor().getFullName(),
                run.getPostedAt(),
                run.getCreatedAt(),
                run.getUpdatedAt(),
                run.getNotes(),
                issueDtos,
                outputDtos,
                expenseDtos,
                costingDto
        );
    }
}
