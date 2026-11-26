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
            BigDecimal actualUsed = mi.getActualConsumedQty().compareTo(BigDecimal.ZERO) > 0
                    ? mi.getActualConsumedQty()
                    : (mi.isConfirmed() ? mi.getIssuedQty() : BigDecimal.ZERO);

            BigDecimal planned = mi.getPlannedQty();
            if (!mi.isConfirmed() && !run.isActualsRecorded() && !run.getStatus().isFinalized()) {
                mi.setVarianceQty(BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP));
                mi.setVariancePct(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
                mi.setVarianceFlagged(false);
                continue;
            }

            BigDecimal diff = actualUsed.subtract(planned).setScale(4, RoundingMode.HALF_UP);
            BigDecimal pct = planned.compareTo(BigDecimal.ZERO) > 0
                    ? diff.multiply(new BigDecimal("100")).divide(planned, 2, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
            boolean flagged = planned.compareTo(BigDecimal.ZERO) > 0 && pct.abs().compareTo(tolerance) > 0;

            mi.setVarianceQty(diff);
            mi.setVariancePct(pct);
            mi.setVarianceFlagged(flagged);
            if (flagged) {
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
            BigDecimal planned = mi.getPlannedQty();
            BigDecimal actual = mi.getActualConsumedQty().compareTo(BigDecimal.ZERO) > 0 || run.isActualsRecorded()
                    ? mi.getActualConsumedQty()
                    : mi.getIssuedQty();
            boolean hasMeasurement = run.getStatus().isFinalized() || run.isActualsRecorded() || mi.isConfirmed();

            BigDecimal varQty = hasMeasurement ? actual.subtract(planned).setScale(4, RoundingMode.HALF_UP) : BigDecimal.ZERO;
            BigDecimal varPct = (hasMeasurement && planned.compareTo(BigDecimal.ZERO) > 0)
                    ? varQty.multiply(new BigDecimal("100")).divide(planned, 2, RoundingMode.HALF_UP)
                    : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
            VarianceStatus matStatus = (!hasMeasurement || planned.compareTo(BigDecimal.ZERO) <= 0)
                    ? VarianceStatus.NOT_APPLICABLE
                    : (varPct.abs().compareTo(tolerance) > 0 ? VarianceStatus.ABOVE_TOLERANCE : VarianceStatus.WITHIN_TOLERANCE);

            return new MaterialVarianceDto(
                    mi.getInventoryItem().getId(),
                    mi.getInventoryItem().getCode(),
                    mi.getMaterialNameSnapshot() != null ? mi.getMaterialNameSnapshot() : mi.getInventoryItem().getName(),
                    mi.getItemRole(),
                    planned,
                    mi.getIssuedQty(),
                    actual,
                    mi.getWastageQty(),
                    mi.getReturnedQty(),
                    mi.getUnitCode(),
                    varQty,
                    varPct,
                    matStatus,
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
}
