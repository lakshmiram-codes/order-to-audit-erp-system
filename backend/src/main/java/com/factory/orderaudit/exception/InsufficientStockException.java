package com.factory.orderaudit.exception;

import lombok.Getter;

import java.math.BigDecimal;

@Getter
public class InsufficientStockException extends RuntimeException {
    private final String itemName;
    private final BigDecimal available;
    private final BigDecimal requested;
    private final BigDecimal shortage;

    public InsufficientStockException(String itemName, BigDecimal available, BigDecimal requested) {
        super(String.format("Insufficient stock for %s: available=%s, requested=%s, shortage=%s",
                itemName, available.stripTrailingZeros().toPlainString(),
                requested.stripTrailingZeros().toPlainString(),
                requested.subtract(available).stripTrailingZeros().toPlainString()));
        this.itemName = itemName;
        this.available = available;
        this.requested = requested;
        this.shortage = requested.subtract(available);
    }
}
