package com.factory.orderaudit.production;

import com.factory.orderaudit.config.AppProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

import static com.factory.orderaudit.production.ProductionDtos.*;

@Service
@RequiredArgsConstructor
public class ProductionVarianceService {

    private final AppProperties appProperties;

    public BigDecimal getTolerancePct() {
        return appProperties.getFactory().getVarianceTolerancePct();
    }

    public void applyAndCompute(ProductionRun run) {
        BigDecimal tolerance = getTolerancePct();
        boolean anyConsumptionAlert = false;

        for (MaterialIssue mi : run.getMaterialIssues()) {
            MeasuredMaterialVariance computed = computeLineVariance(run, mi, tolerance);
            mi.setVarianceQty(computed.varianceQty());
            mi.setVariancePct(computed.variancePct());
            mi.setVarianceFlagged(computed.varianceStatus() == VarianceStatus.ABOVE_TOLERANCE);
            if (mi.isVarianceFlagged()) {
                anyConsumptionAlert = true;
            }
        }

        run.setConsumptionAlert(anyConsumptionAlert);

        if (run.getActualGoodOutput() != null && run.getExpectedOutputQty() != null
                && run.getExpectedOutputQty().compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal yieldVarPct = run.getActualGoodOutput().subtract(run.getExpectedOutputQty())
                    .multiply(new BigDecimal("100"))
                    .divide(run.getExpectedOutputQty(), 2, RoundingMode.HALF_UP);
            run.setYieldVariancePct(yieldVarPct);
            run.setYieldAlert(yieldVarPct.abs().compareTo(tolerance) > 0);
        } else {
            run.setYieldVariancePct(null);
            run.setYieldAlert(false);
        }
    }

    @Transactional(readOnly = true)
    public ProductionVarianceDto buildVarianceReport(ProductionRun run) {
        BigDecimal tolerance = getTolerancePct();
        BigDecimal expectedOut = run.getExpectedOutputQty();
        BigDecimal actualGood = run.getActualGoodOutput();
        BigDecimal rejected = run.getDamagedOutputQty() != null ? run.getDamagedOutputQty() : BigDecimal.ZERO;
        String outputUnit = run.getExpectedOutputUnitCode() != null
                ? run.getExpectedOutputUnitCode()
                : run.getProduct().getUnitCode();

        BigDecimal shortfall = BigDecimal.ZERO;
        BigDecimal yieldPct = run.getYieldVariancePct();
        VarianceStatus yieldStatus = VarianceStatus.NOT_APPLICABLE;

        if (actualGood != null && expectedOut != null && expectedOut.compareTo(BigDecimal.ZERO) > 0) {
            shortfall = expectedOut.subtract(actualGood).max(BigDecimal.ZERO);
            if (yieldPct == null) {
                yieldPct = actualGood.subtract(expectedOut)
                        .multiply(new BigDecimal("100"))
                        .divide(expectedOut, 2, RoundingMode.HALF_UP);
            }
            yieldStatus = yieldPct.abs().compareTo(tolerance) > 0
                    ? VarianceStatus.ABOVE_TOLERANCE
                    : VarianceStatus.WITHIN_TOLERANCE;
        }

        List<MaterialVarianceDto> materials = run.getMaterialIssues().stream().map(mi -> {
            MeasuredMaterialVariance computed = computeLineVariance(run, mi, tolerance);
            return new MaterialVarianceDto(
                    mi.getInventoryItem().getId(),
                    mi.getInventoryItem().getCode(),
                    mi.getMaterialNameSnapshot() != null ? mi.getMaterialNameSnapshot() : mi.getInventoryItem().getName(),
                    mi.getItemRole(),
                    mi.getPlannedQty(),
                    mi.getIssuedQty(),
                    computed.actualConsumedQty(),
                    mi.getWastageQty(),
                    mi.getReturnedQty(),
                    mi.getUnitCode(),
                    computed.varianceQty(),
                    computed.variancePct(),
                    computed.varianceStatus(),
                    mi.getRemarks()
            );
        }).toList();

        return new ProductionVarianceDto(
                run.getId(),
                run.getRunNumber(),
                run.getProduct().getName(),
                run.getPackSize() != null ? run.getPackSize().getPackLabel() : null,
                run.getStatus(),
                tolerance,
                expectedOut,
                actualGood,
                rejected,
                outputUnit,
                shortfall,
                yieldPct,
                yieldStatus,
                run.isYieldAlert(),
                run.isConsumptionAlert(),
                materials
        );
    }

    private MeasuredMaterialVariance computeLineVariance(ProductionRun run, MaterialIssue mi, BigDecimal tolerance) {
        BigDecimal planned = mi.getPlannedQty();
        boolean hasActuals = run.isActualsRecorded()
                || run.getStatus().isFinalized()
                || run.getStatus() == ProductionRunStatus.MATERIALS_ISSUED;

        if (!hasActuals) {
            return new MeasuredMaterialVariance(
                    BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP),
                    BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP),
                    BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                    VarianceStatus.NOT_APPLICABLE
            );
        }

        // Preserve legitimate zero consumption when actuals are explicitly recorded (or legacy MATERIALS_ISSUED uses issuedQty)
        BigDecimal actualUsed = (run.isActualsRecorded() || run.getStatus().isFinalized())
                ? mi.getActualConsumedQty()
                : (mi.isConfirmed() ? mi.getIssuedQty() : BigDecimal.ZERO);

        if (planned == null || planned.compareTo(BigDecimal.ZERO) <= 0) {
            return new MeasuredMaterialVariance(
                    actualUsed,
                    BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP),
                    BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
                    VarianceStatus.NOT_APPLICABLE
            );
        }

        BigDecimal diff = actualUsed.subtract(planned).setScale(4, RoundingMode.HALF_UP);
        BigDecimal pct = diff.multiply(new BigDecimal("100")).divide(planned, 2, RoundingMode.HALF_UP);
        VarianceStatus status = pct.abs().compareTo(tolerance) > 0
                ? VarianceStatus.ABOVE_TOLERANCE
                : VarianceStatus.WITHIN_TOLERANCE;
        return new MeasuredMaterialVariance(actualUsed, diff, pct, status);
    }

    private record MeasuredMaterialVariance(
            BigDecimal actualConsumedQty,
            BigDecimal varianceQty,
            BigDecimal variancePct,
            VarianceStatus varianceStatus
    ) {}
}
