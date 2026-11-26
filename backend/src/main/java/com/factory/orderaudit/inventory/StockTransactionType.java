package com.factory.orderaudit.inventory;

public enum StockTransactionType {
    OPENING,
    PURCHASE_RECEIPT,
    PRODUCTION_ISSUE,
    PACKAGING_CONSUMPTION,
    PACKAGING_WASTAGE,
    PRODUCTION_OUTPUT,
    DISPATCH,
    ADJUSTMENT_IN,
    ADJUSTMENT_OUT,
    STOCK_REVERSAL
}
