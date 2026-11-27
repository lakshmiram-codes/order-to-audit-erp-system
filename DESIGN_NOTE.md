# Technical Design Note: Order-to-Audit Manufacturing ERP
**Centre for Digital Infrastructure, NIT Tiruchirappalli — Winter Internship 2026**

## 1. Architecture & Data Model
The application is a **modular monolith** built on Java 21, Spring Boot 3.5.0, Spring Security (stateless JWT + token versioning), PostgreSQL 15+ (Flyway `V1`–`V10`, Hibernate `ddl-auto=validate`), and React 18 / TypeScript / Tailwind CSS (white/light ERP interface). Monetary figures use `NUMERIC(14,2)` / `BigDecimal` (`RoundingMode.HALF_UP`); quantities and average unit costs use `NUMERIC(14,4)`.

```mermaid
erDiagram
    CUSTOMERS ||--o{ SALES_ORDERS : places
    SALES_ORDERS ||--|{ SALES_ORDER_ITEMS : lines
    SALES_ORDERS ||--o| INVOICES : generates
    INVOICES ||--|{ INVOICE_ITEMS : lines
    INVOICES ||--o{ DISPATCHES : ships
    DISPATCHES ||--|{ DISPATCH_ITEMS : items
    INVOICES ||--o{ CREDIT_NOTES : reverses
    PAYMENTS ||--|{ PAYMENT_ALLOCATIONS : allocates
    INVOICES ||--o{ PAYMENT_ALLOCATIONS : settles
    PRODUCTS ||--o{ PRODUCT_PACK_SIZES : variants
    PRODUCTS ||--o{ BILL_OF_MATERIALS : recipe_versions
    BILL_OF_MATERIALS ||--|{ BOM_ITEMS : requires
    BILL_OF_MATERIALS ||--o{ PRODUCTION_RUNS : executes
    PRODUCTION_RUNS ||--|{ MATERIAL_ISSUES : issues_returns
    PRODUCTION_RUNS ||--o{ PRODUCTION_EXPENSES : overheads
    PRODUCTION_RUNS ||--o| COSTING_RECORDS : cost_per_packet
    INVENTORY_ITEMS ||--|| STOCK_BALANCES : current_qty_value
    INVENTORY_ITEMS ||--|{ STOCK_LEDGER : immutable_audit
    PURCHASES ||--|{ PURCHASE_ITEMS : receipts
```

## 2. Ledger-Based Inventory, Valuation & Concurrency
- **Append-Only Ledger:** Every movement appends a row to `stock_ledger` (protected by `@Immutable` and PostgreSQL trigger `trg_stock_ledger_immutable` blocking `UPDATE`/`DELETE`) with `transaction_type`, `quantity_delta`, `balance_after`, `unit_cost`, `total_cost`, and `source_doc_*` links.
- **Zero-Drift Carrying Valuation:** Receipts update weighted average unit cost on `stock_balances` (`PESSIMISTIC_WRITE`). `consumeStock()` treats `stock_balances.total_value` as authoritative: partial issues compute `currentValue * qty / currentQty` (`HALF_UP`), final exhaustion consumes exact remaining `total_value`, and `newValue = currentValue - totalCost` prevents rounding drift and negative carrying values. Production returns and cancellations restore exact proportional/issued value via `recordReceiptWithTotalCost()`.

## 3. BOM, Production Runs & Costing
- **Versioned BOM & Pack Sizes:** Single active BOM per product/pack scope (`V8`), read-only scaling calculator, and per-pack finished goods isolation (`200 g` vs `500 g`).
- **Two-Stage Production (`V9`):** `PLANNED` → `IN_PROGRESS` (pessimistic stock issue, wastage/returns) → `COMPLETED` (stocking only `actualGoodOutput`, excluding rejected units) or safe `CANCELLED` reversal (blocked once actuals/output exist).
- **Variances & Cost per Packet:** Flags material and yield variances outside configurable `3.00%` tolerance (benchmark: `+5.00%` oil, `-6.00%` yield). Cost per packet allocates actual consumed raw material (`₹3,435.00`), packaging (`₹620.00`), and direct overheads (`₹1,800.00`) over `188` good packets (`₹31.1436/pkt` → `₹31.14`).

## 4. Sales-to-Dispatch, GST Billing & Audit Controls (`V10`)
- **Authorization & Idempotency:** JWT filter validates `user.active`, `!user.accountLocked`, and `tokenVersion`; `@PreAuthorize` and service row-scoping enforce 5-role RBAC and `SALESMAN` IDOR isolation (including user-scoped `idempotency_key` checks before order retrieval).
- **Aggregated Stock Check & Approval:** `SalesOrderService` resolves authoritative backend prices via `PricingService`, aggregates duplicate product + pack-size order lines before stock validation/approval, and uses `PESSIMISTIC_WRITE` locking to prevent concurrent duplicate approvals without deducting stock prematurely.
- **Centralized GST & Snapshots:** `GstCalculationService` compares factory state code (`33`) vs customer state code (`CGST 2.5% + SGST 2.5%` intrastate; `IGST 5%` interstate). `InvoiceSequenceService` generates concurrency-safe April–March FY numbers (`INV/YYYY-YY/0001`). Immutable snapshots (`seller_*`, `customer_*`, line prices/taxes, terms) drive OpenPDF generation.
- **Partial Dispatch & Credit Notes:** `DispatchService` supports `DRAFT` → `CONFIRMED` partial/full dispatches (`dispatch_items`) with atomic FG stock deduction (`DISPATCH`). Partial and full credit notes on dispatched invoices record financial reversals without silently restoring inventory or altering confirmed dispatch records.
