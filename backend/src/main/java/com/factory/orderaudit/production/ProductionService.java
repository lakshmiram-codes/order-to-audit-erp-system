package com.factory.orderaudit.production;

import com.factory.orderaudit.audit.AuditService;
import com.factory.orderaudit.bom.BillOfMaterials;
import com.factory.orderaudit.bom.BomItem;
import com.factory.orderaudit.bom.BomRepository;
import com.factory.orderaudit.bom.BomService;
import com.factory.orderaudit.config.AppProperties;
import com.factory.orderaudit.costing.CostingService;
import com.factory.orderaudit.exception.BusinessException;
import com.factory.orderaudit.exception.ResourceNotFoundException;
import com.factory.orderaudit.inventory.*;
import com.factory.orderaudit.product.Product;
import com.factory.orderaudit.product.ProductRepository;
import com.factory.orderaudit.product.UnitConversionService;
import com.factory.orderaudit.user.User;
import com.factory.orderaudit.user.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.factory.orderaudit.inventory.InventoryDtos.StockConsumptionResult;
import static com.factory.orderaudit.production.ProductionDtos.*;

@Service
@RequiredArgsConstructor
public class ProductionService {

    private final ProductionRunRepository runRepository;
    private final ProductionOutputRepository outputRepository;
    private final ProductionExpenseRepository expenseRepository;
    private final ProductRepository productRepository;
    private final BomRepository bomRepository;
    private final BomService bomService;
    private final InventoryItemRepository inventoryItemRepository;
    private final StockBalanceRepository stockBalanceRepository;
    private final InventoryService inventoryService;
    private final UnitConversionService unitConversionService;
    private final CostingService costingService;
    private final UserService userService;
    private final AuditService auditService;
    private final AppProperties appProperties;

    @Transactional
    public ProductionRunDto createRun(CreateProductionRunRequest req) {
        User supervisor = userService.getCurrentUser();
        Product product = productRepository.findById(req.productId())
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + req.productId()));

        BillOfMaterials bom = (req.bomId() != null)
                ? bomRepository.findDetailedById(req.bomId())
                        .orElseThrow(() -> new ResourceNotFoundException("BOM not found: " + req.bomId()))
                : bomRepository.findFirstByProductIdAndActiveTrueOrderByVersionNumberDesc(product.getId())
                        .flatMap(b -> bomRepository.findDetailedById(b.getId()))
                        .orElseThrow(() -> new BusinessException("No active BOM found for product: " + product.getName()));

        if (!bom.getProduct().getId().equals(product.getId())) {
            throw new BusinessException("Selected BOM does not belong to selected product");
        }

        BigDecimal expectedOutput = bomService.scaleQuantity(bom.getExpectedOutputQty(), bom.getBatchSize(), req.batchSize());

        ProductionRun run = new ProductionRun();
        run.setRunNumber("PR-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        run.setProduct(product);
        run.setBom(bom);
        run.setBatchSize(req.batchSize());
        run.setProductionDate(req.productionDate() != null ? req.productionDate() : LocalDate.now());
        run.setExpectedOutputQty(expectedOutput);
        run.setStatus(ProductionRunStatus.CREATED);
        run.setSupervisor(supervisor);
        run.setNotes(req.notes());

        for (BomItem bi : bom.getItems()) {
            MaterialIssue mi = new MaterialIssue();
            mi.setProductionRun(run);
            mi.setInventoryItem(bi.getInventoryItem());
            mi.setItemRole(bi.getItemRole());
            mi.setPlannedQty(bomService.scaleQuantity(bi.getStandardQty(), bom.getBatchSize(), req.batchSize()));
            mi.setUnitCode(bi.getUnitCode());
            run.getMaterialIssues().add(mi);
        }

        ProductionRun saved = runRepository.save(run);
        auditService.log("PRODUCTION_RUN", saved.getId(), "CREATED",
                saved.getRunNumber() + " for " + product.getName() + " batch=" + req.batchSize());
        return toDto(saved);
    }

    @Transactional
    public ProductionRunDto issueMaterials(Long runId, IssueMaterialsRequest req) {
        User currentUser = userService.getCurrentUser();
        ProductionRun run = runRepository.findDetailedById(runId)
                .orElseThrow(() -> new ResourceNotFoundException("Production run not found: " + runId));

        if (run.getStatus() == ProductionRunStatus.POSTED) {
            throw new BusinessException("Cannot issue materials to an already posted production run");
        }

        Map<Long, MaterialIssue> issuesByItemId = run.getMaterialIssues().stream()
                .collect(Collectors.toMap(mi -> mi.getInventoryItem().getId(), Function.identity()));

        BigDecimal tolerance = appProperties.getFactory().getVarianceTolerancePct();
        boolean anyAlert = run.isConsumptionAlert();

        for (MaterialIssueItemRequest itemReq : req.items()) {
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
            mi.setWastageQty(wastageInBomUnit);
            mi.setUnitCost(result.unitCost());
            mi.setTotalCost(result.totalCost());
            applyConsumptionVariance(mi, tolerance);
            mi.setConfirmed(true);
            mi.setConfirmedAt(OffsetDateTime.now());

            if (mi.isVarianceFlagged()) {
                anyAlert = true;
            }
        }

        run.setConsumptionAlert(anyAlert);
        if (run.getStatus() == ProductionRunStatus.CREATED) {
            run.setStatus(ProductionRunStatus.MATERIALS_ISSUED);
        }
        ProductionRun saved = runRepository.save(run);

        auditService.log("PRODUCTION_RUN", saved.getId(), "MATERIALS_ISSUED",
                saved.getRunNumber() + " materials issued; consumptionAlert=" + saved.isConsumptionAlert());
        return toDto(saved);
    }

    @Transactional
    public ProductionRunDto recordOutputAndPost(Long runId, RecordOutputRequest req) {
        User currentUser = userService.getCurrentUser();
        ProductionRun run = runRepository.findDetailedById(runId)
                .orElseThrow(() -> new ResourceNotFoundException("Production run not found: " + runId));

        if (run.getStatus() == ProductionRunStatus.POSTED) {
            throw new BusinessException("Production run is already posted: " + run.getRunNumber());
        }

        // Ensure all raw materials were issued before posting
        boolean unissuedRaw = run.getMaterialIssues().stream()
                .anyMatch(mi -> mi.getItemRole() == InventoryItemType.RAW_MATERIAL && !mi.isConfirmed());
        if (unissuedRaw) {
            throw new BusinessException("All planned raw materials must be issued before posting production output");
        }

        BigDecimal goodQty = req.goodOutputQty();
        BigDecimal damagedOutput = req.damagedOutputQty() != null ? req.damagedOutputQty() : BigDecimal.ZERO;
        BigDecimal rawWastage = req.rawMaterialWastageQty() != null ? req.rawMaterialWastageQty() : BigDecimal.ZERO;
        BigDecimal damagedPouches = req.damagedPouchesQty() != null ? req.damagedPouchesQty() : BigDecimal.ZERO;
        BigDecimal cartonsUsed = req.cartonsUsed() != null ? req.cartonsUsed() : BigDecimal.ZERO;
        BigDecimal tolerance = appProperties.getFactory().getVarianceTolerancePct();
        boolean anyConsumptionAlert = run.isConsumptionAlert();

        // Deduct packaging materials from stock if not already confirmed
        for (MaterialIssue mi : run.getMaterialIssues()) {
            if (mi.getItemRole() != InventoryItemType.PACKAGING_MATERIAL || mi.isConfirmed()) {
                continue;
            }
            InventoryItem item = mi.getInventoryItem();
            boolean isCarton = (req.cartonInventoryItemId() != null && req.cartonInventoryItemId().equals(item.getId()))
                    || item.getName().toLowerCase().contains("carton");
            boolean isPouch = (req.pouchInventoryItemId() != null && req.pouchInventoryItemId().equals(item.getId()))
                    || (!isCarton && item.getName().toLowerCase().contains("pouch"));

            if (isPouch) {
                StockConsumptionResult goodConsume = inventoryService.consumeStock(
                        item.getId(),
                        goodQty,
                        mi.getUnitCode(),
                        StockTransactionType.PACKAGING_CONSUMPTION,
                        "PRODUCTION_RUN",
                        run.getId(),
                        run.getRunNumber(),
                        run.getProductionDate(),
                        currentUser,
                        "Good packet pouches used in " + run.getRunNumber()
                );
                BigDecimal totalPkgQty = goodQty;
                BigDecimal totalPkgCost = goodConsume.totalCost();
                if (damagedPouches.compareTo(BigDecimal.ZERO) > 0) {
                    StockConsumptionResult wasteConsume = inventoryService.consumeStock(
                            item.getId(),
                            damagedPouches,
                            mi.getUnitCode(),
                            StockTransactionType.PACKAGING_WASTAGE,
                            "PRODUCTION_RUN",
                            run.getId(),
                            run.getRunNumber(),
                            run.getProductionDate(),
                            currentUser,
                            "Damaged pouches wastage in " + run.getRunNumber()
                    );
                    totalPkgQty = totalPkgQty.add(damagedPouches);
                    totalPkgCost = totalPkgCost.add(wasteConsume.totalCost());
                }
                mi.setIssuedQty(totalPkgQty);
                mi.setWastageQty(damagedPouches);
                mi.setUnitCost(goodConsume.unitCost());
                mi.setTotalCost(totalPkgCost.setScale(2, RoundingMode.HALF_UP));
                applyConsumptionVariance(mi, tolerance);
                mi.setConfirmed(true);
                mi.setConfirmedAt(OffsetDateTime.now());
            } else if (isCarton) {
                BigDecimal used = cartonsUsed.compareTo(BigDecimal.ZERO) > 0
                        ? cartonsUsed
                        : goodQty.divide(BigDecimal.valueOf(Math.max(1, run.getProduct().getPacketsPerCarton())), 0, RoundingMode.CEILING);
                if (used.compareTo(BigDecimal.ZERO) > 0) {
                    StockConsumptionResult cartonConsume = inventoryService.consumeStock(
                            item.getId(),
                            used,
                            mi.getUnitCode(),
                            StockTransactionType.PACKAGING_CONSUMPTION,
                            "PRODUCTION_RUN",
                            run.getId(),
                            run.getRunNumber(),
                            run.getProductionDate(),
                            currentUser,
                            "Cartons used in " + run.getRunNumber()
                    );
                    mi.setIssuedQty(used);
                    mi.setUnitCost(cartonConsume.unitCost());
                    mi.setTotalCost(cartonConsume.totalCost());
                    applyConsumptionVariance(mi, tolerance);
                }
                mi.setConfirmed(true);
                mi.setConfirmedAt(OffsetDateTime.now());
            } else {
                // Other packaging materials (e.g. labels) scale 1:1 with good packets
                StockConsumptionResult otherConsume = inventoryService.consumeStock(
                        item.getId(),
                        goodQty,
                        mi.getUnitCode(),
                        StockTransactionType.PACKAGING_CONSUMPTION,
                        "PRODUCTION_RUN",
                        run.getId(),
                        run.getRunNumber(),
                        run.getProductionDate(),
                        currentUser,
                        "Packaging material used in " + run.getRunNumber()
                );
                mi.setIssuedQty(goodQty);
                mi.setUnitCost(otherConsume.unitCost());
                mi.setTotalCost(otherConsume.totalCost());
                applyConsumptionVariance(mi, tolerance);
                mi.setConfirmed(true);
                mi.setConfirmedAt(OffsetDateTime.now());
            }

            if (mi.isVarianceFlagged()) {
                anyConsumptionAlert = true;
            }
        }

        // Yield variance = ((Actual Good Output - Expected Output) / Expected Output) * 100
        BigDecimal yieldVarPct = goodQty.subtract(run.getExpectedOutputQty())
                .multiply(new BigDecimal("100"))
                .divide(run.getExpectedOutputQty(), 2, RoundingMode.HALF_UP);
        boolean yieldAlert = yieldVarPct.abs().compareTo(tolerance) > 0;

        run.setActualGoodOutput(goodQty);
        run.setDamagedOutputQty(damagedOutput);
        run.setRawMaterialWastageQty(rawWastage);
        run.setDamagedPackagingQty(damagedPouches);
        run.setCartonsUsed(cartonsUsed);
        run.setYieldVariancePct(yieldVarPct);
        run.setYieldAlert(yieldAlert);
        run.setConsumptionAlert(anyConsumptionAlert);
        run.setStatus(ProductionRunStatus.POSTED);
        run.setPostedAt(OffsetDateTime.now());
        run.setPostedBy(currentUser);

        ProductionOutput output = new ProductionOutput();
        output.setProductionRun(run);
        output.setGoodOutputQty(goodQty);
        output.setDamagedOutputQty(damagedOutput);
        output.setRawWastageQty(rawWastage);
        output.setDamagedPouchesQty(damagedPouches);
        output.setCartonsUsedQty(cartonsUsed);
        output.setRecordedBy(currentUser);
        output.setRemarks(req.remarks());
        run.getOutputs().add(output);

        ProductionRun saved = runRepository.save(run);

        // Calculate costing and post finished goods to inventory
        var costingRecord = costingService.calculateOrUpdateForRun(saved);

        InventoryItem fgItem = inventoryItemRepository.findByProductId(saved.getProduct().getId())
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

        auditService.log("PRODUCTION_RUN", saved.getId(), "POSTED",
                saved.getRunNumber() + " good=" + goodQty + " yieldVar=" + yieldVarPct + "%");
        return toDto(saved);
    }

    @Transactional
    public ProductionRunDto addExpense(Long runId, AddExpenseRequest req) {
        User currentUser = userService.getCurrentUser();
        ProductionRun run = runRepository.findDetailedById(runId)
                .orElseThrow(() -> new ResourceNotFoundException("Production run not found: " + runId));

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

        if (run.getStatus() == ProductionRunStatus.POSTED) {
            costingService.calculateOrUpdateForRun(run);
        }

        auditService.log("PRODUCTION_RUN", run.getId(), "EXPENSE_ADDED",
                run.getRunNumber() + " " + type + " ₹" + exp.getAmount());
        return toDto(run);
    }

    @Transactional(readOnly = true)
    public List<ProductionRunDto> list(LocalDate fromDate, LocalDate toDate) {
        return runRepository.search(fromDate, toDate).stream()
                .map(r -> toDto(runRepository.findDetailedById(r.getId()).orElse(r)))
                .toList();
    }

    @Transactional(readOnly = true)
    public ProductionRunDto get(Long id) {
        ProductionRun run = runRepository.findDetailedById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Production run not found: " + id));
        return toDto(run);
    }

    private void applyConsumptionVariance(MaterialIssue mi, BigDecimal tolerancePct) {
        BigDecimal planned = mi.getPlannedQty();
        BigDecimal diff = mi.getIssuedQty().subtract(planned).setScale(4, RoundingMode.HALF_UP);
        BigDecimal pct = planned.compareTo(BigDecimal.ZERO) > 0
                ? diff.multiply(new BigDecimal("100")).divide(planned, 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;
        mi.setVarianceQty(diff);
        mi.setVariancePct(pct);
        if (mi.getItemRole() == InventoryItemType.PACKAGING_MATERIAL) {
            // Packaging under-use due to lower output is already captured in Yield Variance; flag excess packaging usage/wastage
            mi.setVarianceFlagged(pct.compareTo(tolerancePct) > 0);
        } else {
            mi.setVarianceFlagged(pct.abs().compareTo(tolerancePct) > 0);
        }
    }

    private ProductionRunDto toDto(ProductionRun run) {
        List<MaterialIssueDto> issueDtos = run.getMaterialIssues().stream().map(mi -> {
            BigDecimal available = stockBalanceRepository.findById(mi.getInventoryItem().getId())
                    .map(StockBalance::getQuantityOnHand)
                    .orElse(BigDecimal.ZERO);
            return new MaterialIssueDto(
                    mi.getId(),
                    mi.getInventoryItem().getId(),
                    mi.getInventoryItem().getCode(),
                    mi.getInventoryItem().getName(),
                    mi.getItemRole(),
                    mi.getPlannedQty(),
                    mi.getIssuedQty(),
                    mi.getWastageQty(),
                    mi.getUnitCode(),
                    available,
                    mi.getVarianceQty(),
                    mi.getVariancePct(),
                    mi.isVarianceFlagged(),
                    mi.getUnitCost(),
                    mi.getTotalCost(),
                    mi.isConfirmed()
            );
        }).toList();

        List<ProductionExpenseDto> expenseDtos = expenseRepository.findByProductionRunIdOrderByRecordedAtAsc(run.getId())
                .stream().map(ProductionExpenseDto::from).toList();

        CostingService.CostingDto costingDto = costingService.getByRunId(run.getId());

        return new ProductionRunDto(
                run.getId(),
                run.getRunNumber(),
                run.getProduct().getId(),
                run.getProduct().getName(),
                run.getBom().getId(),
                run.getBom().getVersionNumber(),
                run.getBatchSize(),
                run.getProductionDate(),
                run.getExpectedOutputQty(),
                run.getActualGoodOutput(),
                run.getDamagedOutputQty(),
                run.getRawMaterialWastageQty(),
                run.getDamagedPackagingQty(),
                run.getCartonsUsed(),
                run.getYieldVariancePct(),
                run.isYieldAlert(),
                run.isConsumptionAlert(),
                run.getStatus(),
                run.getSupervisor().getFullName(),
                run.getPostedAt(),
                run.getNotes(),
                issueDtos,
                expenseDtos,
                costingDto
        );
    }
}
