# Functional & Non-Functional Requirements

**System:** Order-to-Audit Manufacturing ERP for a Small Food Manufacturer  
**Reference:** *Problem Statement - Winter Internship Application - 2026.pdf* (Centre for Digital Infrastructure, NIT Tiruchirappalli)

---

## 1. Functional Requirements

### FR-1: Authentication & Role-Based Access Control
- **FR-1.1:** Stateless JWT authentication (`POST /api/auth/login`, `GET /api/auth/me`) with BCrypt password hashing.
- **FR-1.2:** Enforce five distinct roles (`SALESMAN`, `ADMIN`, `PRODUCTION_SUPERVISOR`, `ACCOUNTANT_AUDITOR`, `OWNER`) on both Spring Security (`@PreAuthorize`) and React Router (`ProtectedRoute`).
- **FR-1.3:** Scope `SALESMAN` queries to assigned customers (`CustomerService`) and own submitted orders (`SalesOrderService`).
- **FR-1.4:** Enforce strictly read-only access for `ACCOUNTANT_AUDITOR`.

### FR-2: Master Data & Pricing
- **FR-2.1:** Manage Products (`SKU`, `HSN`, `GST %`, base selling price, pack weight, packets per carton), Pack Sizes, and Product Price Lists.
- **FR-2.2:** Manage Customers (`RETAILER`, `DISTRIBUTOR`, `GSTIN`, `state`, `stateCode`, billing/shipping addresses, assigned salesman) and Customer-specific pricing overrides (`PricingService`).
- **FR-2.3:** Manage Suppliers (`code`, `name`, `GSTIN`, `state`, `stateCode`, contact details).
- **FR-2.4:** Manage Inventory Items across `RAW_MATERIAL`, `PACKAGING_MATERIAL`, `WIP`, and `FINISHED_GOOD` with reorder levels.

### FR-3: Purchases & Ledger-Based Inventory
- **FR-3.1:** Create purchase orders and receive items into stock (`DRAFT` → `RECEIVED` or immediate receipt).
- **FR-3.2:** Maintain immutable, source-linked `stock_ledger` entries satisfying `Closing = Opening + Receipts - Issues - Dispatches ± Adjustments`.
- **FR-3.3:** Recompute **Weighted Average Unit Cost** on every purchase/opening/production receipt.
- **FR-3.4:** Prevent negative inventory and provide item/date-filtered stock summaries, low-stock alerts, and audited stock adjustments.

### FR-4: Bill of Materials (BOM) & Unit Conversion
- **FR-4.1:** Define versioned BOMs per finished product with batch size, expected output, raw materials, packaging materials, effective date, and active flag.
- **FR-4.2:** Preserve historical BOM versions so past production runs remain reproducible.
- **FR-4.3:** Convert compatible units (`kg ↔ g`, `litre ↔ ml`, `piece`, `packet`, `carton`) and reject incompatible category conversions (`UnitConversionService`).

### FR-5: Production Runs, Variances & Costing
- **FR-5.1:** Create production runs from active BOMs, scaling planned material quantities and expected output to batch size while showing available raw stock.
- **FR-5.2:** Record and confirm actual raw material issues (`CREATED` → `MATERIALS_ISSUED`), deducting raw stock atomically.
- **FR-5.3:** Record actual good output, damaged finished goods, raw material wastage, damaged packaging (e.g. pouches), and cartons used (`POSTED`), automatically adding good packets to finished goods stock.
- **FR-5.4:** Compute Consumption Variance % and Yield Variance % against a configurable tolerance (`3.00%`), flagging violations without confusing packaging wastage with finished good yield loss.
- **FR-5.5:** Record direct run expenses (`LABOUR`, `GAS_POWER`, `OTHER`) and calculate `CostingRecord` (`cost_per_packet` and estimated tax-exclusive margin).

### FR-6: Field Sales Orders (Online & Offline), GST Billing & Dispatch
- **FR-6.1:** Mobile-friendly salesman order entry with automatic customer/product price resolution and GST preview.
- **FR-6.2:** Offline order capture stored in browser IndexedDB (`offlineQueue.ts`) with UUID `idempotency_key` to prevent duplicates on sync.
- **FR-6.3:** Admin review workflow: edit quantities/prices before approval, view live finished-goods stock sufficiency/shortage, approve (strict or backorder), or reject with reason.
- **FR-6.4:** Generate immutable Financial-Year GST Tax Invoices (`INV/YYYY-YY/NNNN`) applying `CGST + SGST` for intra-state and `IGST` for inter-state transactions, downloadable as PDF (`InvoicePdfService`), and cancellable only via `CreditNote`.
- **FR-6.5:** Transactional dispatch (`POST /api/invoices/{id}/dispatch`) verifying non-cancelled invoice, preventing duplicate dispatch, and deducting finished goods stock (blocking insufficient stock with `409 Conflict` and exact shortage).

### FR-7: Payments, Receivables & Audit Reports
- **FR-7.1:** Record customer payments (`CASH`, `UPI`, `NEFT`, `CHEQUE`) and allocate across invoices while preventing over-allocation (`allocated <= invoiceOutstanding` and `sum(allocations) <= paymentAmount`).
- **FR-7.2:** Compute customer-wise receivables and ageing buckets (`0–30`, `31–60`, `61–90`, `90+` days).
- **FR-7.3:** Provide Executive Owner Dashboard (real API metrics, date filters, Recharts charts, variance alerts) and all 16 mandatory audit reports exportable to CSV, Excel (`.xlsx`), and PDF.

---

## 2. Non-Functional Requirements

| Category | Requirement & Implementation |
| --- | --- |
| **Financial Precision** | All currency uses `BigDecimal` / PostgreSQL `NUMERIC(14,2)` (`RoundingMode.HALF_UP`); quantities & unit costs use `NUMERIC(14,4)`—zero `float`/`double` arithmetic. |
| **Concurrency & Atomicity** | Stock mutations run inside `@Transactional` methods acquiring `SELECT ... FOR UPDATE` (`PESSIMISTIC_WRITE`) on `stock_balances` to serialize simultaneous dispatches/issues. |
| **Data Immutability & Auditability** | `stock_ledger` is append-only; posted invoices cannot be deleted (`CreditNote` required); production posting and dispatch are idempotent; `audit_logs` captures user, entity, action, and timestamp. |
| **Security** | Stateless JWT (`HS256`, >= 32-char secret via env vars), BCrypt password hashing, JPA parameter binding against SQL injection, configurable CORS, centralized `GlobalExceptionHandler` hiding stack internals. |
| **Usability & Responsiveness** | Responsive Tailwind UI with collapsible desktop sidebar, mobile drawer, and `< 1 minute` mobile salesman order flow. |
| **Deployability & Testability** | Single-command `docker-compose.yml`, `.env.example`, Swagger UI (`/swagger-ui.html`), and automated JUnit 5 + Embedded PostgreSQL test suite executing the full 9-step benchmark. |
