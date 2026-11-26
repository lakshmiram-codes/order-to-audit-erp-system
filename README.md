# Order-to-Audit Manufacturing ERP System

**NIT Tiruchirappalli — Centre for Digital Infrastructure (Winter Internship 2026)**

An integrated, modular-monolithic manufacturing ERP built for a small-scale South Indian packaged snacks manufacturer (**Cauvery Traditional Snacks Pvt. Ltd.**, Tamil Nadu). Every transaction is entered once at its source and flows automatically across **Sales → Order Verification → GST Invoicing → Dispatch → Inventory Ledger → BOM Production → Costing → Receivables → Audit Reports**.

---

## 1. Technology Stack & Justification

- **Backend:** Java 21, Spring Boot 3.5.0, Spring Web, Spring Data JPA, Spring Security (Stateless JWT + BCrypt), Flyway, OpenPDF, Apache POI, Apache Commons CSV, Springdoc OpenAPI.
- **Frontend:** React 18, TypeScript, Vite, Tailwind CSS, React Router, Axios, React Hook Form + Zod, Recharts, Lucide React, IndexedDB (offline order queue).
- **Database:** PostgreSQL 15+ with Flyway versioned migrations (`V1__init_schema.sql`, `V2__seed_reference_data.sql`) and `BigDecimal` decimal arithmetic.

*Why this stack?* Spring Boot + PostgreSQL provides ACID transactions, row-level pessimistic locking (`SELECT ... FOR UPDATE`) for concurrent stock safety, and native `NUMERIC` precision for financial and GST calculations; React + TypeScript + Tailwind delivers a single responsive web application serving both desktop back-office roles and mobile field salesmen with IndexedDB offline queuing.

---

## 2. Implemented Scope (vs. Problem Statement Section 6)

### Must Have
- [x] Role-based authentication & RBAC (5 roles enforced in Spring Security `@PreAuthorize` & React Router)
- [x] Customer, Supplier, Product, Raw Material, Packaging, and Versioned BOM masters
- [x] Mobile-friendly field order entry (`< 1 min`) and Admin verification / quantity & price editing / approval
- [x] GST Tax Invoice PDF generation (OpenPDF) with Financial-Year numbering (`INV/2026-27/0001`) and Intra-state (`CGST + SGST`) vs Inter-state (`IGST`) tax calculation
- [x] Production run workflow: planned vs actual material consumption, output & packaging wastage recording, automatic raw material deduction and finished-goods receipt
- [x] Production variance analysis (3% configurable tolerance) for yield and consumption
- [x] Ledger-based traceable stock summary and source-linked stock ledger
- [x] All 16 reports exportable to CSV, Excel (`.xlsx`), and PDF

### Should Have
- [x] Supplier & Purchase management with automatic inventory update and Weighted Average valuation
- [x] Customer payments, invoice allocation, over-allocation prevention, outstanding balances, and 0–30 / 31–60 / 61–90 / 90+ ageing
- [x] Production Cost per Packet calculation with Labour, Gas/Power, and Overhead allocation + estimated margin
- [x] GST Outward Supplies summary mapped to GSTR-1 / GSTR-3B categories (internal audit summary, not live GSTN filing)
- [x] Variance alerts (`> 3%`) and Executive Owner Dashboard with real API-backed Recharts visualizations
- [x] Credit Note cancellation workflow preserving posted invoice history and audit trail

### Stretch Goals Implemented
- [x] **Offline order capture with PWA & sync:** Web App Manifest (`frontend/public/manifest.webmanifest`), static shell Service Worker (`frontend/public/sw.js`), and IndexedDB queue (`frontend/src/utils/offlineQueue.ts`) with UUID `idempotencyKey` preventing duplicate orders on automatic or manual reconnect sync
- [x] **Multi-pack-size production & sales:** Dedicated finished-goods stock per `ProductPackSize` (e.g., `200 g` and `500 g` sharing the same base snack BOM)
- [x] **Reorder levels & low-stock alerts:** Tracked per item on `/api/inventory/alerts` and Inventory Reconciliation UI (`/api/inventory/reconciliation`)
- [x] **Batch number & expiry date fields:** Supported on purchase receipt items

---

## 3. Role Credentials & Production Security (`dev` vs `prod` Profiles)

Demo accounts and Section 5 benchmark master data are **restricted to `dev` / `demo` / `test` Spring profiles** (`@Profile({"dev", "demo", "test"})` in `UserSeeder` and `BenchmarkDataSeeder`).
- **Production (`SPRING_PROFILES_ACTIVE=prod`):** Demo seeding is disabled (`app.seed.demo-users=false`, `app.seed.benchmark=false`), and `JWT_SECRET` must be supplied as a strong external secret (`>= 32` characters; placeholder secrets are rejected at startup by `JwtService`).
- **Development / Demo (`SPRING_PROFILES_ACTIVE=dev`):** Seeds the accounts below using `APP_DEMO_PASSWORD` (default in `.env.example`: `Password@123`):

| Role | Username | Purpose |
| --- | --- | --- |
| `SALESMAN` | `salesman_a` | Field orders for assigned customer **Retailer A** (Tamil Nadu) |
| `SALESMAN` | `salesman_b` | Field orders for assigned customer **Distributor B** (Karnataka) |
| `ADMIN` | `admin` | Order approval, customer/product/purchase management, GST invoices, dispatch, payments |
| `PRODUCTION_SUPERVISOR` | `supervisor` | BOM recipes, material issue, production run output/wastage, run expenses |
| `ACCOUNTANT_AUDITOR` | `auditor` | Strictly read-only access to all registers, GST summary, ledgers, audit trail, exports |
| `OWNER` | `owner` | Executive KPIs, variance alerts, cost per packet, receivables |

---

## 4. Database Setup & Local Run Commands

### Option A: Single-Command Docker Compose (Recommended)
```bash
cp .env.example .env
docker compose up --build
```
- Frontend UI: `http://localhost:5173`
- Backend API: `http://localhost:8080`
- Swagger / OpenAPI UI: `http://localhost:8080/swagger-ui.html`

### Option B: Local PostgreSQL + Maven + Vite
1. Create PostgreSQL database and user matching `.env.example`:
   ```sql
   CREATE USER order_audit_user WITH PASSWORD 'change_me_strong_password';
   CREATE DATABASE order_audit_db OWNER order_audit_user;
   ```
2. Start Backend (Java 21):
   ```bash
   cd backend
   mvn spring-boot:run
   ```
   Flyway automatically applies `V1__init_schema.sql` & `V2__seed_reference_data.sql`, and `UserSeeder` + `BenchmarkDataSeeder` load all 6 role logins and Section 5 master data on first boot.
3. Start Frontend (Node 20+):
   ```bash
   cd frontend
   npm install
   npm run dev
   ```

---

## 5. Running Automated Tests

All tests run against an isolated in-process PostgreSQL engine (`io.zonky.test:embedded-postgres`) with full Flyway migrations:
```bash
cd backend
mvn test
```
Tests include:
- `AuthControllerIntegrationTest` — JWT login, invalid credentials, unauthenticated 401, RBAC 403 enforcement
- `SalesmanAuthorizationIntegrationTest` — cross-salesman isolation on customer detail, pricing, order creation, invoices, and PDF downloads
- `AccountingConcurrencyIntegrationTest` — concurrent payment allocation (`PESSIMISTIC_WRITE` lock) & concurrent atomic financial-year invoice numbering (`invoice_sequences`)
- `InventoryCorrectnessIntegrationTest` — `oldValue - totalCost` weighted average precision, `kg/g` & `litre/ml` increase adjustments, reconciliation detection/correction, and DB-level `trg_stock_ledger_immutable` enforcement
- `PackagingAndPackSizeIntegrationTest` — BOM-driven packaging consumption without hard-coded names and multi-pack-size (`500 g` vs `200 g`) isolated finished-goods stock sharing a base BOM
- `UnitConversionServiceTest` & `JwtServiceProdValidationTest` — unit conversions, incompatible unit rejection, and `prod` JWT secret enforcement
- `ConcurrencyAndIntegrityIntegrationTest` — multi-threaded concurrent dispatch protection using `PESSIMISTIC_WRITE` lock
- `BenchmarkScenarioIntegrationTest` — end-to-end automated execution of all 9 steps of Section 5

---

## 6. Section 5 Benchmark Results & Costing Assumptions

| Check | Expected | Verified Output | Notes |
| --- | --- | --- | --- |
| Flour closing balance | 120 kg (`100 + 60 - 40`) | **120 kg** | Weighted avg rate becomes `₹43.125/kg` |
| Oil closing balance | 19.5 L (`30 - 10.5`) | **19.5 L** | At `₹140/L` |
| Spice mix closing balance | 3.8 kg (`5 - 1.2`) | **3.8 kg** | At `₹200/kg` |
| Pouches closing balance | 306 pcs (`500 - 188 - 6`) | **306 pcs** | 188 consumption + 6 packaging wastage |
| Cartons closing balance | 21 pcs (`30 - 9`) | **21 pcs** | 9 cartons actually used |
| Finished goods after run | 238 pkts (`50 + 188`) | **238 pkts** | Damaged pouches not deducted from good output |
| Finished goods after dispatch | 88 pkts (`238 - 150`) | **88 pkts** | Deducted atomically on Retailer A dispatch |
| Yield variance | `-6%` (flagged) | **-6.00% (Flagged)** | `(188 - 200) / 200 * 100` (> 3% tolerance) |
| Oil consumption variance | `+5%` (flagged) | **+5.00% (Flagged)** | `(10.5 - 10) / 10 * 100` (> 3% tolerance) |
| Retailer A invoice | `₹7,500 + ₹187.50 CGST + ₹187.50 SGST = ₹7,875` | **₹7,875.00** | Intra-state (Tamil Nadu `33`) @ 5% GST |
| Retailer A outstanding | `₹3,875` | **₹3,875.00** | After `₹4,000` payment allocation |
| Distributor B order (120 pkts) | Shortage of 32 pkts flagged; IGST if invoiced | **Shortage 32 pkts; Dispatch blocked (HTTP 409)** | Inter-state (Karnataka `29`) preview/invoice shows `₹300` IGST (`₹6,300` total) |
| Cost per packet | Valuation + overhead rule stated | **₹31.14 / packet (`₹31.1436`)** | See breakdown below |

### Costing & Valuation Breakdown (Step 8)
- **Inventory Valuation Method:** Weighted Average Valuation (`(openingValue + receiptValue) / (openingQty + receiptQty)`).
  - Flour: `(100 × ₹42 + 60 × ₹45) / 160 = ₹6,900 / 160 = ₹43.125/kg` → `40 kg × ₹43.125 = ₹1,725.00`
  - Oil: `10.5 L × ₹140.00 = ₹1,470.00`
  - Spice mix: `1.2 kg × ₹200.00 = ₹240.00`
  - **Total Raw Material Cost = ₹3,435.00**
- **Packaging Cost (including wastage):**
  - Pouches: `(188 used + 6 damaged) × ₹2.50 = ₹485.00`
  - Cartons: `9 × ₹15.00 = ₹135.00`
  - **Total Packaging Cost = ₹620.00**
- **Overheads & Allocation Rule:** Direct run Labour (`₹1,200.00`) + Gas/Power (`₹600.00`) = `₹1,800.00`. **100% of run materials, packaging (including damaged packaging wastage), and direct overheads are allocated across the 188 actual good packets**, ensuring yield loss and wastage transparently flow into unit cost.
- **Total Run Cost:** `₹3,435.00 + ₹620.00 + ₹1,800.00 = ₹5,855.00`
- **Cost per Good Packet:** `₹5,855.00 / 188 = ₹31.1436` (`₹31.14`)
- **Estimated Margin (Tax-Exclusive):** Selling price `₹50.00 - ₹31.1436 = ₹18.86 / packet` (`37.71%`).

---

## 7. Known Limitations
1. GST Summary maps outward invoices into GSTR-1 / GSTR-3B categories for internal audit preparation; live GSTN/NIC e-Invoice & e-Way Bill API submission is intentionally out of scope.
2. Tally XML export is not included; auditor-ready CSV, Excel (`.xlsx`), and PDF exports are provided for all 16 reports.
3. Production overheads are entered directly per production run rather than pooled monthly across indirect factory overhead accounts.
