package com.factory.orderaudit.product;

import com.factory.orderaudit.exception.BusinessException;
import com.factory.orderaudit.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;

@Service
@RequiredArgsConstructor
public class UnitConversionService {

    private final UnitOfMeasureRepository unitRepository;

    public BigDecimal convert(BigDecimal quantity, String fromUnitCode, String toUnitCode) {
        return convert(quantity, fromUnitCode, toUnitCode, null);
    }

    public BigDecimal convert(BigDecimal quantity, String fromUnitCode, String toUnitCode, Integer packetsPerCarton) {
        if (quantity == null) {
            throw new BusinessException("Quantity cannot be null");
        }
        String from = normalize(fromUnitCode);
        String to = normalize(toUnitCode);
        if (from.equals(to)) {
            return quantity.setScale(4, RoundingMode.HALF_UP);
        }

        UnitOfMeasure fromUnit = unitRepository.findById(from)
                .orElseThrow(() -> new ResourceNotFoundException("Unknown unit: " + fromUnitCode));
        UnitOfMeasure toUnit = unitRepository.findById(to)
                .orElseThrow(() -> new ResourceNotFoundException("Unknown unit: " + toUnitCode));

        if (!fromUnit.getCategory().equals(toUnit.getCategory())
                || !fromUnit.getBaseUnitCode().equals(toUnit.getBaseUnitCode())) {
            throw new BusinessException(String.format(
                    "Incompatible unit conversion from %s (%s) to %s (%s)",
                    fromUnit.getCode(), fromUnit.getCategory(),
                    toUnit.getCode(), toUnit.getCategory()));
        }

        BigDecimal fromFactor = resolveFactor(fromUnit, packetsPerCarton);
        BigDecimal toFactor = resolveFactor(toUnit, packetsPerCarton);

        BigDecimal inBase = quantity.multiply(fromFactor);
        return inBase.divide(toFactor, 4, RoundingMode.HALF_UP);
    }

    public boolean areCompatible(String unitA, String unitB) {
        String a = normalize(unitA);
        String b = normalize(unitB);
        if (a.equals(b)) {
            return true;
        }
        UnitOfMeasure uA = unitRepository.findById(a)
                .orElseThrow(() -> new ResourceNotFoundException("Unknown unit: " + unitA));
        UnitOfMeasure uB = unitRepository.findById(b)
                .orElseThrow(() -> new ResourceNotFoundException("Unknown unit: " + unitB));
        return uA.getCategory().equals(uB.getCategory()) && uA.getBaseUnitCode().equals(uB.getBaseUnitCode());
    }

    public String requireValidUnit(String code) {
        String normalized = normalize(code);
        unitRepository.findById(normalized)
                .orElseThrow(() -> new BusinessException("Unknown unit code: " + code));
        return normalized;
    }

    private BigDecimal resolveFactor(UnitOfMeasure unit, Integer packetsPerCarton) {
        if ("carton".equals(unit.getCode()) && packetsPerCarton != null && packetsPerCarton > 0) {
            return BigDecimal.valueOf(packetsPerCarton);
        }
        return unit.getConversionToBase();
    }

    private String normalize(String code) {
        if (code == null || code.isBlank()) {
            throw new BusinessException("Unit code is required");
        }
        String trimmed = code.trim().toLowerCase();
        return switch (trimmed) {
            case "l", "ltr", "litres", "liter", "liters" -> "litre";
            case "kgs" -> "kg";
            case "gm", "gms", "gram", "grams" -> "g";
            case "pcs", "pc", "pieces" -> "piece";
            case "pkt", "pkts", "packets" -> "packet";
            case "ctn", "cartons" -> "carton";
            default -> trimmed;
        };
    }
}
