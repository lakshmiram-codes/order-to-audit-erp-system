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
Stock is never arbitrarily overwritten. Every balance in `stock_balances` is derived from and reconciled against an append-only `stock_ledger` table (enforced by `@Immutable` and PostgreSQL trigger `trg_stock_ledger_immutable` blocking `UPDATE`/`DELETE`) recording:
- `transaction_type` (`OPENING`, `PURCHASE_RECEIPT`, `PRODUCTION_ISSUE`, `PACKAGING_CONSUMPTION`, `PACKAGING_WASTAGE`, `PRODUCTION_OUTPUT`, `DISPATCH`, `ADJUSTMENT_IN`, `ADJUSTMENT_OUT`)
- `quantity_delta`, `balance_after`, `unit_cost`, `total_cost`
- `source_doc_type`, `source_doc_id`, `source_doc_number`, `transaction_date`, `created_by`

**Concurrency & Reconciliation:** `InventoryService` acquires a pessimistic row lock (`PESSIMISTIC_WRITE` → `SELECT ... FOR UPDATE`) on `stock_balances` inside `@Transactional` boundaries. `consumeStock` maintains `total_value = oldValue - totalCost` to eliminate rounding drift, and `reconcileStock()` flags any balance-vs-ledger variance for audited correction.

## 3. BOM Consumption, Pack Sizes & Variance Logic
- **Versioned BOMs & Pack Sizes:** `bill_of_materials` versions recipes; `product_pack_sizes` links each pack variant (e.g. `200 g`, `500 g`) to its own isolated `FINISHED_GOOD` `inventory_items` row while sharing the base BOM scaled by weight ratio.
- **BOM-Driven Packaging & Unit Conversion:** `BomItem.packagingRule` (`UNIT_PACK`, `OUTER_CARTON`, `BOM_PROPORTIONAL`) and `packagingUsages` drive packaging consumption/wastage without hard-coded item names. `UnitConversionService` converts `kg ↔ g`, `litre ↔ ml`, `piece`, `packet`, and `carton`, rejecting incompatible categories.
- **Consumption & Yield Variance:**
  $$\text{Consumption Variance \%} = \frac{\text{Actual Issued} - \text{Planned}}{\text{Planned}} \times 100 \qquad \text{Yield Variance \%} = \frac{\text{Actual Good Output} - \text{Expected Output}}{\text{Expected Output}} \times 100$$
  Raw material consumption variances and yield variances exceeding the configurable `3.00%` tolerance (`app.factory.variance-tolerance-pct`) are flagged (`variance_flagged`, `yield_alert`). Packaging wastage (e.g., `6` damaged pouches) is deducted from packaging inventory via `PACKAGING_WASTAGE` without double-deducting from good finished output (`188` packets).

## 4. Valuation, Costing & Overhead Allocation
- **Weighted Average Valuation:** On every receipt (`PURCHASE_RECEIPT` / `OPENING`), `avg_unit_cost` updates atomically:
  $$\text{New Avg Cost} = \frac{\text{Old Total Value} + (\text{Receipt Qty} \times \text{Receipt Rate})}{\text{Old Qty} + \text{Receipt Qty}}$$
  Issues consume stock at `avg_unit_cost` (`₹43.125/kg` for Flour after purchasing 60 kg @ `₹45/kg` over 100 kg @ `₹42/kg`).
- **Cost per Packet:** `CostingService` sums actual raw material cost (`₹3,435.00`), actual packaging cost including damaged pouches and cartons (`₹620.00`), and direct run overheads (`₹1,200` labour + `₹600` gas/power = `₹1,800.00`), allocating 100% of the `₹5,855.00` run cost across the `188` actual good packets (`₹31.1436 / packet` → `₹31.14`), yielding an estimated tax-exclusive margin of `₹18.86 / packet` (`37.71%`).

## 5. GST Billing, Transactions & Audit Trail
- **GST & Concurrency:** Compares customer `state_code` against factory `state_code` (`33`): intra-state generates `CGST (2.5%) + SGST (2.5%)`; inter-state generates `IGST (5%)`. `InvoiceSequenceService` allocates financial-year invoice numbers (`INV/2026-27/0001`) atomically via `invoice_sequences` (`INSERT ... ON CONFLICT DO UPDATE ... RETURNING`), and `PaymentService` acquires `PESSIMISTIC_WRITE` locks in ascending invoice ID order before allocation.
- **Immutability & Idempotency:** Posted invoices cannot be deleted (`CreditNote` required); production posting and dispatch are idempotent; offline PWA orders (`sw.js` + IndexedDB) carry a UUID `idempotency_key`. Every state-changing action writes an `audit_logs` record.
