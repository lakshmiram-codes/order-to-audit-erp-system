package com.factory.orderaudit.bom;

import com.factory.orderaudit.exception.BusinessException;
import com.factory.orderaudit.exception.ResourceNotFoundException;
import com.factory.orderaudit.product.UnitConversionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

import static com.factory.orderaudit.bom.BomDtos.*;

@Service
@RequiredArgsConstructor
public class BomCalculationService {

    private final BomRepository bomRepository;
    private final UnitConversionService unitConversionService;

    @Transactional(readOnly = true)
    public BomCalculationResponse calculate(Long bomId, BigDecimal requestedOutputQty) {
        if (requestedOutputQty == null || requestedOutputQty.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("Requested output quantity must be greater than zero");
        }

        BillOfMaterials bom = bomRepository.findDetailedById(bomId)
                .orElseThrow(() -> new ResourceNotFoundException("BOM not found: " + bomId));
        if (bom.getExpectedOutputQty() == null || bom.getExpectedOutputQty().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException("BOM expected output quantity must be greater than zero");
        }
        if (bom.getItems().isEmpty()) {
            throw new BusinessException("BOM has no components defined for requirement calculation");
        }

        BigDecimal scaleFactor = requestedOutputQty.divide(bom.getExpectedOutputQty(), 8, RoundingMode.HALF_UP);
        Integer packetsPerCarton = bom.getPackSize() != null
                ? bom.getPackSize().getPacketsPerCarton()
                : bom.getProduct().getPacketsPerCarton();

        List<BomCalculationLineDto> lines = bom.getItems().stream().map(bi -> {
            BigDecimal rawScaled = bi.getStandardQty()
                    .multiply(requestedOutputQty)
                    .divide(bom.getExpectedOutputQty(), 8, RoundingMode.HALF_UP);
            BigDecimal scaledQty = roundForUnit(rawScaled, bi.getUnitCode());
            BigDecimal scaledBaseQty = roundForUnit(
                    unitConversionService.convert(scaledQty, bi.getUnitCode(), bi.getInventoryItem().getUnitCode(), packetsPerCarton),
                    bi.getInventoryItem().getUnitCode()
            );

            return new BomCalculationLineDto(
                    bi.getInventoryItem().getId(),
                    bi.getInventoryItem().getCode(),
                    bi.getInventoryItem().getName(),
                    bi.getItemRole(),
                    normalizeDisplay(bi.getStandardQty()),
                    scaledQty,
                    bi.getUnitCode(),
                    normalizeDisplay(bi.getBaseQty()),
                    scaledBaseQty,
                    bi.getInventoryItem().getUnitCode(),
                    bi.getPackagingRule(),
                    bi.getRemarks()
            );
        }).toList();

        return new BomCalculationResponse(
                bom.getId(),
                bom.getBomCode(),
                bom.getVersionNumber(),
                bom.getProduct().getId(),
                bom.getProduct().getName(),
                bom.getPackSize() != null ? bom.getPackSize().getId() : null,
                bom.getPackSize() != null ? bom.getPackSize().getPackLabel() : null,
                normalizeDisplay(bom.getExpectedOutputQty()),
                normalizeDisplay(requestedOutputQty),
                bom.getOutputUnitCode(),
                normalizeDisplay(scaleFactor),
                true,
                lines
        );
    }

    public BigDecimal scaleQuantity(BigDecimal standardQty, BigDecimal bomBatchSize, BigDecimal runBatchSize) {
        return standardQty.multiply(runBatchSize).divide(bomBatchSize, 4, RoundingMode.HALF_UP);
    }

    private BigDecimal roundForUnit(BigDecimal value, String unitCode) {
        String u = unitCode != null ? unitCode.trim().toLowerCase() : "";
        int scale = switch (u) {
            case "piece", "packet", "carton" -> 2;
            default -> 4;
        };
        return normalizeDisplay(value.setScale(scale, RoundingMode.HALF_UP));
    }

    private BigDecimal normalizeDisplay(BigDecimal value) {
        if (value == null) return null;
        if (value.compareTo(BigDecimal.ZERO) == 0) return BigDecimal.ZERO;
        BigDecimal stripped = value.stripTrailingZeros();
        return stripped.scale() < 0 ? stripped.setScale(0, RoundingMode.UNNECESSARY) : stripped;
    }
}
