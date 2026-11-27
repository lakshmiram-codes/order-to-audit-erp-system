package com.factory.orderaudit.invoice;

import com.factory.orderaudit.config.AppProperties;
import com.factory.orderaudit.customer.Customer;
import com.factory.orderaudit.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;

@Service
@RequiredArgsConstructor
public class GstCalculationService {

    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal TWO = new BigDecimal("2");

    private final AppProperties appProperties;

    public record GstLineBreakdown(
            BigDecimal taxableValue,
            BigDecimal gstRate,
            BigDecimal cgstAmount,
            BigDecimal sgstAmount,
            BigDecimal igstAmount,
            BigDecimal totalTax,
            BigDecimal lineTotal
    ) {}

    public String requireFactoryStateCode() {
        String code = appProperties.getFactory().getStateCode();
        if (code == null || code.isBlank()) {
            throw new BusinessException("Factory state code is not configured");
        }
        return code.trim();
    }

    public boolean isInterState(Customer customer) {
        if (customer == null || customer.getStateCode() == null || customer.getStateCode().isBlank()
                || customer.getState() == null || customer.getState().isBlank()) {
            throw new BusinessException("Customer state and state code are required for GST determination");
        }
        String sellerStateCode = requireFactoryStateCode();
        return !customer.getStateCode().trim().equalsIgnoreCase(sellerStateCode);
    }

    public String resolveSupplyTypeLabel(Customer customer) {
        return isInterState(customer) ? "IGST" : "CGST + SGST";
    }

    public GstLineBreakdown calculateLine(BigDecimal taxableValue, BigDecimal gstRate, boolean interState) {
        BigDecimal taxable = (taxableValue != null ? taxableValue : BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        BigDecimal rate = (gstRate != null ? gstRate : BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);

        BigDecimal cgst = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        BigDecimal sgst = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        BigDecimal igst = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

        if (interState) {
            igst = taxable.multiply(rate).divide(HUNDRED, 2, RoundingMode.HALF_UP);
        } else {
            BigDecimal halfRate = rate.divide(TWO, 4, RoundingMode.HALF_UP);
            cgst = taxable.multiply(halfRate).divide(HUNDRED, 2, RoundingMode.HALF_UP);
            sgst = taxable.multiply(halfRate).divide(HUNDRED, 2, RoundingMode.HALF_UP);
        }

        BigDecimal totalTax = cgst.add(sgst).add(igst).setScale(2, RoundingMode.HALF_UP);
        BigDecimal lineTotal = taxable.add(totalTax).setScale(2, RoundingMode.HALF_UP);
        return new GstLineBreakdown(taxable, rate, cgst, sgst, igst, totalTax, lineTotal);
    }
}
