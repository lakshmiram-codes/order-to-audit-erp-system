package com.factory.orderaudit.costing;

import com.factory.orderaudit.exception.BusinessException;
import com.factory.orderaudit.inventory.InventoryItemType;
import com.factory.orderaudit.production.MaterialIssue;
import com.factory.orderaudit.production.ProductionExpense;
import com.factory.orderaudit.production.ProductionRun;
import com.factory.orderaudit.production.ProductionRunStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class CostingService {

    private final CostingRecordRepository costingRecordRepository;

    public record CostingDto(
            Long id,
            Long productionRunId,
            String runNumber,
            String productName,
            LocalDate productionDate,
            BigDecimal rawMaterialCost,
            BigDecimal packagingCost,
            BigDecimal labourCost,
            BigDecimal gasPowerCost,
            BigDecimal otherOverheadCost,
            BigDecimal totalProductionCost,
            BigDecimal goodOutputQty,
            BigDecimal costPerPacket,
            BigDecimal sellingPricePerPacket,
            BigDecimal estimatedMarginPerPacket,
            BigDecimal estimatedMarginPct,
            String valuationMethod,
            String allocationRule,
            OffsetDateTime calculatedAt
    ) {
        public static CostingDto from(CostingRecord cr) {
            return new CostingDto(
                    cr.getId(),
                    cr.getProductionRun().getId(),
                    cr.getProductionRun().getRunNumber(),
                    cr.getProductionRun().getProduct().getName(),
                    cr.getProductionRun().getProductionDate(),
                    cr.getRawMaterialCost(),
                    cr.getPackagingCost(),
                    cr.getLabourCost(),
                    cr.getGasPowerCost(),
                    cr.getOtherOverheadCost(),
                    cr.getTotalProductionCost(),
                    cr.getGoodOutputQty(),
                    cr.getCostPerPacket(),
                    cr.getSellingPricePerPacket(),
                    cr.getEstimatedMarginPerPacket(),
                    cr.getEstimatedMarginPct(),
                    cr.getValuationMethod(),
                    cr.getAllocationRule(),
                    cr.getCalculatedAt()
            );
        }
    }

    @Transactional
    public CostingRecord calculateOrUpdateForRun(ProductionRun run) {
        if (run.getStatus() != ProductionRunStatus.POSTED) {
            throw new BusinessException("Costing can only be finalized for posted production runs");
        }
        BigDecimal goodQty = run.getActualGoodOutput();
        if (goodQty == null || goodQty.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("Actual good output must be > 0 to compute cost per packet");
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

        BigDecimal costPerPacket = totalCost.divide(goodQty, 4, RoundingMode.HALF_UP);
        BigDecimal sellingPrice = (run.getPackSize() != null
                ? run.getPackSize().getSellingPrice()
                : run.getProduct().getBaseSellingPrice()).setScale(2, RoundingMode.HALF_UP);
        BigDecimal marginPerPacket = sellingPrice.subtract(costPerPacket).setScale(4, RoundingMode.HALF_UP);
        BigDecimal marginPct = sellingPrice.compareTo(BigDecimal.ZERO) > 0
                ? marginPerPacket.multiply(new BigDecimal("100")).divide(sellingPrice, 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;

        CostingRecord record = costingRecordRepository.findByProductionRunId(run.getId())
                .orElseGet(CostingRecord::new);
        record.setProductionRun(run);
        record.setRawMaterialCost(rawMaterialCost);
        record.setPackagingCost(packagingCost);
        record.setLabourCost(labourCost);
        record.setGasPowerCost(gasPowerCost);
        record.setOtherOverheadCost(otherOverheadCost);
        record.setTotalProductionCost(totalCost);
        record.setGoodOutputQty(goodQty);
        record.setCostPerPacket(costPerPacket);
        record.setSellingPricePerPacket(sellingPrice);
        record.setEstimatedMarginPerPacket(marginPerPacket);
        record.setEstimatedMarginPct(marginPct);
        record.setValuationMethod("Weighted Average Valuation");
        record.setAllocationRule("Full run costs (raw material, packaging incl. wastage, labour, gas/power) allocated over actual good packets");
        record.setCalculatedAt(OffsetDateTime.now());

        record.getOverheadAllocations().clear();
        addAllocation(record, "LABOUR", labourCost, "Direct run labour allocated across " + goodQty.stripTrailingZeros().toPlainString() + " good packets");
        addAllocation(record, "GAS_POWER", gasPowerCost, "Direct run gas/power allocated across " + goodQty.stripTrailingZeros().toPlainString() + " good packets");
        if (otherOverheadCost.compareTo(BigDecimal.ZERO) > 0) {
            addAllocation(record, "OTHER", otherOverheadCost, "Other direct overheads allocated across " + goodQty.stripTrailingZeros().toPlainString() + " good packets");
        }

        return costingRecordRepository.save(record);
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
