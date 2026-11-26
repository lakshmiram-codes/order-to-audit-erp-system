# Technical Design Note: Order-to-Audit Manufacturing ERP
**Centre for Digital Infrastructure, NIT Tiruchirappalli — Winter Internship 2026**

## 1. Architecture & Data Model
The application is a **modular monolith** (Spring Boot 3.5 / Java 21 + PostgreSQL 15 + React/TypeScript) where sales and production loops converge at `stock_balances` and feed immutable audit and financial reports. All monetary values use `NUMERIC(14,2)` / `BigDecimal` (`RoundingMode.HALF_UP`); quantities and weighted average unit costs use `NUMERIC(14,4)`.

```mermaid
erDiagram
    CUSTOMERS ||--o{ SALES_ORDERS : places
    SALES_ORDERS ||--|{ SALES_ORDER_ITEMS : contains
    SALES_ORDERS ||--o| INVOICES : generates
    INVOICES ||--|{ INVOICE_ITEMS : lines
    INVOICES ||--o| DISPATCHES : ships
    INVOICES ||--o{ CREDIT_NOTES : reverses
    PAYMENTS ||--|{ PAYMENT_ALLOCATIONS : allocates
    INVOICES ||--o{ PAYMENT_ALLOCATIONS : settles

    PRODUCTS ||--|| INVENTORY_ITEMS : finished_good
    PRODUCTS ||--o{ BILL_OF_MATERIALS : recipe_versions
    BILL_OF_MATERIALS ||--|{ BOM_ITEMS : requires
    BILL_OF_MATERIALS ||--o{ PRODUCTION_RUNS : executes
    PRODUCTION_RUNS ||--|{ MATERIAL_ISSUES : consumes
    PRODUCTION_RUNS ||--o{ PRODUCTION_EXPENSES : incurs
    PRODUCTION_RUNS ||--o| COSTING_RECORDS : computes

    INVENTORY_ITEMS ||--|| STOCK_BALANCES : current_qty
    INVENTORY_ITEMS ||--|{ STOCK_LEDGER : immutable_movements
    PURCHASES ||--|{ PURCHASE_ITEMS : receives
```

## 2. Ledger-Based Inventory & Concurrency Control
Stock is never arbitrarily overwritten. Every balance in `stock_balances` is derived from and reconciled against an append-only `stock_ledger` table recording:
- `transaction_type` (`OPENING`, `PURCHASE_RECEIPT`, `PRODUCTION_ISSUE`, `PACKAGING_CONSUMPTION`, `PACKAGING_WASTAGE`, `PRODUCTION_OUTPUT`, `DISPATCH`, `ADJUSTMENT_IN`, `ADJUSTMENT_OUT`)
- `quantity_delta`, `balance_after`, `unit_cost`, `total_cost`
- `source_doc_type`, `source_doc_id`, `source_doc_number`, `transaction_date`, `created_by`

**Concurrency & Negative Stock Guard:** `InventoryService` acquires a pessimistic row lock (`@Lock(LockModeType.PESSIMISTIC_WRITE)` -> `SELECT ... FOR UPDATE`) on `stock_balances` inside `@Transactional` boundaries. Simultaneous dispatches or material issues serialize on the item row, preventing race conditions and negative inventory (`InsufficientStockException` → HTTP `409 Conflict` with exact shortage).

## 3. BOM Consumption, Unit Conversion & Variance Logic
- **Versioned BOMs:** `bill_of_materials` stores `(product_id, version_number, batch_size, expected_output_qty)`. Historical `production_runs` link to the exact BOM version used, ensuring reproducibility when recipes change.
- **Unit Conversion:** `UnitConversionService` normalizes units (`kg ↔ g`, `litre ↔ ml`, `piece`, `packet`, `carton` using configurable `packets_per_carton`) and rejects incompatible category conversions (e.g., `kg` to `litre`).
- **Consumption & Yield Variance:**
  $$\text{Consumption Variance \%} = \frac{\text{Actual Issued} - \text{Planned}}{\text{Planned}} \times 100 \qquad \text{Yield Variance \%} = \frac{\text{Actual Good Output} - \text{Expected Output}}{\text{Expected Output}} \times 100$$
  Raw material consumption variances and yield variances exceeding the configurable `3.00%` tolerance (`app.factory.variance-tolerance-pct`) are flagged (`variance_flagged`, `yield_alert`). Packaging wastage (e.g., `6` damaged pouches) is deducted from packaging inventory via `PACKAGING_WASTAGE` without double-deducting from good finished output (`188` packets).

## 4. Valuation, Costing & Overhead Allocation
- **Weighted Average Valuation:** On every receipt (`PURCHASE_RECEIPT` / `OPENING`), `avg_unit_cost` updates atomically:
  $$\text{New Avg Cost} = \frac{\text{Old Total Value} + (\text{Receipt Qty} \times \text{Receipt Rate})}{\text{Old Qty} + \text{Receipt Qty}}$$
  Issues consume stock at `avg_unit_cost` (`₹43.125/kg` for Flour after purchasing 60 kg @ `₹45/kg` over 100 kg @ `₹42/kg`).
- **Cost per Packet:** `CostingService` sums actual raw material cost (`₹3,435.00`), actual packaging cost including damaged pouches and cartons (`₹620.00`), and direct run overheads (`₹1,200` labour + `₹600` gas/power = `₹1,800.00`), allocating 100% of the `₹5,855.00` run cost across the `188` actual good packets (`₹31.1436 / packet` → `₹31.14`), yielding an estimated tax-exclusive margin of `₹18.86 / packet` (`37.71%`).

## 5. GST Billing, Transactions & Audit Trail
- **GST Determination:** Compares customer `state_code` against factory `state_code` (`33` Tamil Nadu): intra-state generates `CGST (2.5%) + SGST (2.5%)`; inter-state generates `IGST (5%)`. Invoice numbers sequence strictly per Indian financial year (`INV/2026-27/0001`).
- **Immutability & Idempotency:** Posted invoices cannot be deleted (reversals require a `CreditNote` row); production posting and dispatch check state + unique constraints (`dispatches.invoice_id`) to guarantee idempotency; offline mobile orders carry a client UUID `idempotency_key`. Every state-changing action writes an `audit_logs` record with actor, entity, action, and timestamp.
