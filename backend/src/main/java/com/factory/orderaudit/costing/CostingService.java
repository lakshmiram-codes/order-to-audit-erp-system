package com.factory.orderaudit.costing;

import com.factory.orderaudit.audit.AuditService;
import com.factory.orderaudit.exception.BusinessException;
import com.factory.orderaudit.exception.ResourceNotFoundException;
import com.factory.orderaudit.inventory.InventoryItemType;
import com.factory.orderaudit.inventory.StockBalance;
import com.factory.orderaudit.inventory.StockBalanceRepository;
import com.factory.orderaudit.product.UnitConversionService;
import com.factory.orderaudit.production.MaterialIssue;
import com.factory.orderaudit.production.ProductionExpense;
import com.factory.orderaudit.production.ProductionRun;
import com.factory.orderaudit.production.ProductionRunRepository;
import com.factory.orderaudit.production.ProductionRunStatus;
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
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class CostingService {

    private final CostingRecordRepository costingRecordRepository;
    private final ProductionRunRepository productionRunRepository;
    private final StockBalanceRepository stockBalanceRepository;
    private final UnitConversionService unitConversionService;
    private final UserService userService;
    private final AuditService auditService;

    public record CostingDto(
            Long id,
            Long productionRunId,
            String runNumber,
            String productName,
            LocalDate productionDate,
            CostingStatus status,
            BigDecimal rawMaterialCost,
            BigDecimal packagingCost,
            BigDecimal labourCost,
            BigDecimal gasPowerCost,
            BigDecimal otherOverheadCost,
            BigDecimal plannedProductionCost,
            BigDecimal totalProductionCost,
            BigDecimal costVarianceAmount,
            BigDecimal costVariancePct,
            BigDecimal goodOutputQty,
            BigDecimal costPerPacket,
            BigDecimal sellingPricePerPacket,
            BigDecimal estimatedMarginPerPacket,
            BigDecimal estimatedMarginPct,
            String valuationMethod,
            String allocationRule,
            OffsetDateTime calculatedAt,
            OffsetDateTime finalizedAt,
            String finalizedByUsername
    ) {
        public static CostingDto from(CostingRecord cr) {
            return new CostingDto(
                    cr.getId(),
                    cr.getProductionRun().getId(),
                    cr.getProductionRun().getRunNumber(),
                    cr.getProductionRun().getProduct().getName(),
                    cr.getProductionRun().getProductionDate(),
                    cr.getStatus(),
                    cr.getRawMaterialCost(),
                    cr.getPackagingCost(),
                    cr.getLabourCost(),
                    cr.getGasPowerCost(),
                    cr.getOtherOverheadCost(),
                    cr.getPlannedProductionCost(),
                    cr.getTotalProductionCost(),
                    cr.getCostVarianceAmount(),
                    cr.getCostVariancePct(),
                    cr.getGoodOutputQty(),
                    cr.getCostPerPacket(),
                    cr.getSellingPricePerPacket(),
                    cr.getEstimatedMarginPerPacket(),
                    cr.getEstimatedMarginPct(),
                    cr.getValuationMethod(),
                    cr.getAllocationRule(),
                    cr.getCalculatedAt(),
                    cr.getFinalizedAt(),
                    cr.getFinalizedBy() != null ? cr.getFinalizedBy().getUsername() : null
            );
        }
    }

    @Transactional(readOnly = true)
    public boolean isFinalized(Long runId) {
        return costingRecordRepository.findByProductionRunId(runId)
                .map(cr -> cr.getStatus() == CostingStatus.FINALIZED)
                .orElse(false);
    }

    @Transactional
    public CostingRecord calculateOrUpdateForRun(ProductionRun run) {
        if (run.getStatus() != ProductionRunStatus.POSTED && run.getStatus() != ProductionRunStatus.COMPLETED) {
            throw new BusinessException("Costing can only be calculated for completed or posted production runs");
        }

        Optional<CostingRecord> existingOpt = costingRecordRepository.findWithLockByProductionRunId(run.getId());
        if (existingOpt.isPresent() && existingOpt.get().getStatus() == CostingStatus.FINALIZED) {
            throw new BusinessException("Costing record for run " + run.getRunNumber() + " is FINALIZED and locked against mutation");
        }

        BigDecimal goodQty = run.getActualGoodOutput() != null ? run.getActualGoodOutput() : BigDecimal.ZERO;
        if (goodQty.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException("Actual good output cannot be negative");
        }

        BigDecimal rawMaterialCost = run.getMaterialIssues().stream()
                .filter(mi -> mi.getItemRole() == InventoryItemType.RAW_MATERIAL)
                .map(MaterialIssue::getTotalCost)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);

        BigDecimal packagingCost = run.getMaterialIssues().stream()
                .filter(mi -> mi.getItemRole() == InventoryItemType.PACKAGING_MATERIAL)
                .map(MaterialIssue::getTotalCost)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);

        Integer packetsPerCarton = run.getPackSize() != null
                ? run.getPackSize().getPacketsPerCarton()
                : run.getProduct().getPacketsPerCarton();

        BigDecimal plannedCost = BigDecimal.ZERO;
        for (MaterialIssue mi : run.getMaterialIssues()) {
            BigDecimal plannedBase = mi.getPlannedBaseQty();
            if (plannedBase == null) {
                plannedBase = unitConversionService.convert(
                        mi.getPlannedQty(), mi.getUnitCode(), mi.getInventoryItem().getUnitCode(), packetsPerCarton);
            }
            BigDecimal rate = mi.getUnitCost() != null && mi.getUnitCost().compareTo(BigDecimal.ZERO) > 0
                    ? mi.getUnitCost()
                    : stockBalanceRepository.findById(mi.getInventoryItem().getId())
                            .map(StockBalance::getAvgUnitCost)
                            .orElse(BigDecimal.ZERO);
            plannedCost = plannedCost.add(plannedBase.multiply(rate));
        }
        plannedCost = plannedCost.setScale(2, RoundingMode.HALF_UP);

        BigDecimal labourCost = BigDecimal.ZERO;
        BigDecimal gasPowerCost = BigDecimal.ZERO;
        BigDecimal otherOverheadCost = BigDecimal.ZERO;
        for (ProductionExpense exp : run.getExpenses()) {
            switch (exp.getExpenseType().toUpperCase()) {
                case "LABOUR" -> labourCost = labourCost.add(exp.getAmount());
                case "GAS_POWER" -> gasPowerCost = gasPowerCost.add(exp.getAmount());
                default -> otherOverheadCost = otherOverheadCost.add(exp.getAmount());
            }
        }
        labourCost = labourCost.setScale(2, RoundingMode.HALF_UP);
        gasPowerCost = gasPowerCost.setScale(2, RoundingMode.HALF_UP);
        otherOverheadCost = otherOverheadCost.setScale(2, RoundingMode.HALF_UP);

        BigDecimal totalCost = rawMaterialCost
                .add(packagingCost)
                .add(labourCost)
                .add(gasPowerCost)
                .add(otherOverheadCost)
                .setScale(2, RoundingMode.HALF_UP);

        BigDecimal costVarianceAmount = totalCost.subtract(plannedCost).setScale(2, RoundingMode.HALF_UP);
        BigDecimal costVariancePct = plannedCost.compareTo(BigDecimal.ZERO) > 0
                ? costVarianceAmount.multiply(new BigDecimal("100")).divide(plannedCost, 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

        BigDecimal sellingPrice = (run.getPackSize() != null
                ? run.getPackSize().getSellingPrice()
                : run.getProduct().getBaseSellingPrice()).setScale(2, RoundingMode.HALF_UP);

        BigDecimal costPerPacket;
        BigDecimal marginPerPacket;
        BigDecimal marginPct;
        if (goodQty.compareTo(BigDecimal.ZERO) > 0) {
            costPerPacket = totalCost.divide(goodQty, 4, RoundingMode.HALF_UP);
            marginPerPacket = sellingPrice.subtract(costPerPacket).setScale(4, RoundingMode.HALF_UP);
            marginPct = sellingPrice.compareTo(BigDecimal.ZERO) > 0
                    ? marginPerPacket.multiply(new BigDecimal("100")).divide(sellingPrice, 2, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        } else {
            costPerPacket = BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);
            marginPerPacket = BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);
            marginPct = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }

        CostingRecord record = existingOpt.orElseGet(CostingRecord::new);
        record.setProductionRun(run);
        record.setStatus(CostingStatus.PROVISIONAL);
        record.setRawMaterialCost(rawMaterialCost);
        record.setPackagingCost(packagingCost);
        record.setLabourCost(labourCost);
        record.setGasPowerCost(gasPowerCost);
        record.setOtherOverheadCost(otherOverheadCost);
        record.setPlannedProductionCost(plannedCost);
        record.setTotalProductionCost(totalCost);
        record.setCostVarianceAmount(costVarianceAmount);
        record.setCostVariancePct(costVariancePct);
        record.setGoodOutputQty(goodQty.setScale(4, RoundingMode.HALF_UP));
        record.setCostPerPacket(costPerPacket);
        record.setSellingPricePerPacket(sellingPrice);
        record.setEstimatedMarginPerPacket(marginPerPacket);
        record.setEstimatedMarginPct(marginPct);
        record.setValuationMethod("Weighted Average Carrying-Value Valuation");
        record.setAllocationRule(goodQty.compareTo(BigDecimal.ZERO) > 0
                ? "Full run costs (raw material, packaging incl. wastage, labour, gas/power) allocated over actual good packets"
                : "Zero good output recorded; costs captured without packet division");
        record.setCalculatedAt(OffsetDateTime.now());

        record.getOverheadAllocations().clear();
        String outputDesc = goodQty.compareTo(BigDecimal.ZERO) > 0
                ? goodQty.stripTrailingZeros().toPlainString() + " good packets"
                : "0 good packets (zero-output run)";
        addAllocation(record, "LABOUR", labourCost, "Direct run labour allocated across " + outputDesc);
        addAllocation(record, "GAS_POWER", gasPowerCost, "Direct run gas/power allocated across " + outputDesc);
        if (otherOverheadCost.compareTo(BigDecimal.ZERO) > 0) {
            addAllocation(record, "OTHER", otherOverheadCost, "Other direct overheads allocated across " + outputDesc);
        }

        return costingRecordRepository.save(record);
    }

    @Transactional
    public CostingDto recalculateForRun(Long runId) {
        ProductionRun run = productionRunRepository.findDetailedById(runId)
                .orElseThrow(() -> new ResourceNotFoundException("Production run not found: " + runId));
        CostingRecord saved = calculateOrUpdateForRun(run);
        return CostingDto.from(saved);
    }

    @Transactional
    public CostingDto finalizeForRun(Long runId) {
        User currentUser = userService.getCurrentUser();
        ProductionRun run = productionRunRepository.findDetailedById(runId)
                .orElseThrow(() -> new ResourceNotFoundException("Production run not found: " + runId));

        Optional<CostingRecord> existingOpt = costingRecordRepository.findWithLockByProductionRunId(runId);
        if (existingOpt.isPresent() && existingOpt.get().getStatus() == CostingStatus.FINALIZED) {
            throw new BusinessException("Costing for run " + run.getRunNumber() + " is already FINALIZED");
        }

        CostingRecord record = calculateOrUpdateForRun(run);
        record.setStatus(CostingStatus.FINALIZED);
        record.setFinalizedAt(OffsetDateTime.now());
        record.setFinalizedBy(currentUser);
        CostingRecord saved = costingRecordRepository.save(record);

        auditService.log("COSTING", saved.getId(), "COST_FINALIZED",
                "Run " + run.getRunNumber()
                        + " total=₹" + saved.getTotalProductionCost()
                        + " planned=₹" + saved.getPlannedProductionCost()
                        + " variance=" + saved.getCostVariancePct() + "%"
                        + " cost/pkt=₹" + saved.getCostPerPacket()
                        + " finalized by " + currentUser.getUsername());
        return CostingDto.from(saved);
    }

    private void addAllocation(CostingRecord record, String category, BigDecimal amount, String basis) {
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        OverheadAllocation oa = new OverheadAllocation();
        oa.setCostingRecord(record);
        oa.setExpenseCategory(category);
        oa.setAllocatedAmount(amount);
        oa.setBasis(basis);
        record.getOverheadAllocations().add(oa);
    }

    @Transactional(readOnly = true)
    public List<CostingDto> list(LocalDate fromDate, LocalDate toDate) {
        return costingRecordRepository.findAllDetailed(fromDate, toDate).stream()
                .map(CostingDto::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public CostingDto getByRunId(Long runId) {
        return costingRecordRepository.findByProductionRunId(runId)
                .map(CostingDto::from)
                .orElse(null);
    }
}
