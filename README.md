# Order-to-Audit Manufacturing ERP System

**NIT Tiruchirappalli — Centre for Digital Infrastructure (Winter Internship 2026)**

---

## 1. Project Overview

An integrated, modular-monolithic manufacturing ERP built for a small-scale South Indian packaged snacks manufacturer (**Cauvery Traditional Snacks Pvt. Ltd.**, Tamil Nadu). Every transaction is entered once at its source and flows automatically across:

**Sales → Order Verification → GST Invoicing → Dispatch → Inventory Ledger → BOM Production → Costing → Receivables → Audit Reports**

The application implements the full Section 5 benchmark scenario, strict 5-role RBAC enforcement, ledger-based stock traceability, weighted average costing, concurrency-safe GST invoicing and payment allocation, and auditor-ready CSV / Excel / PDF exports.

---

## 2. Technology Stack

- **Backend:** Java 21, Spring Boot 3.5.0, Spring Web, Spring Data JPA (Hibernate with `ddl-auto=validate`), Spring Security (Stateless JWT + BCrypt), Bean Validation, Flyway, PostgreSQL JDBC Driver, OpenPDF, Apache POI, Apache Commons CSV, Springdoc OpenAPI.
- **Frontend:** React 18, TypeScript, Vite, Tailwind CSS, React Router, Axios, React Hook Form + Zod, Recharts, Lucide React, IndexedDB (offline order queue).
- **Database:** PostgreSQL 15+ with Flyway versioned SQL migrations (`V1__init_schema.sql`, `V2__seed_reference_data.sql`, `V3__audit_corrections.sql`) and `BigDecimal` financial precision.
- **Containers:** Docker & Docker Compose (`postgres:15-alpine`, `eclipse-temurin:21-jdk/jre-alpine`, `nginx:alpine`).

*Why this stack?* Spring Boot + PostgreSQL provide ACID transactions, pessimistic row-level locking (`SELECT ... FOR UPDATE`) for concurrent stock/payment/invoice safety, and native `NUMERIC` precision for GST and costing; React + TypeScript + Tailwind CSS provide a responsive, light-themed enterprise ERP interface for desktop back-office roles and mobile field salesmen.

---

## 3. Prerequisites

| Tool | Required Version | Notes |
| --- | --- | --- |
| **Java JDK** | 21 LTS | Set `JAVA_HOME` to JDK 21 if multiple JDKs are installed |
| **Apache Maven** | 3.9+ | Required to build/run backend directly without Docker |
| **PostgreSQL** | 15+ | Local service or Docker `postgres:15-alpine` container |
| **Node.js & npm** | Node 20+ / npm 10+ | Required for frontend TypeScript check, dev server, and production build |
| **Docker & Docker Compose** | Optional | Required only for containerized startup |

---

## 4. Repository Structure

```text
order-to-audit-system/
├── .env.example                 # Root environment template (backend, database, Docker, Vite)
├── docker-compose.yml           # Multi-service orchestration (postgres, backend, frontend)
├── README.md                    # Setup, startup, migration, API docs, and troubleshooting guide
├── REQUIREMENTS.md              # Functional & non-functional requirements
├── ER_DIAGRAM.md                # Entities, relationships, foreign keys, constraints
├── ROLE_PERMISSION_MATRIX.md    # Permissions across all 5 ERP roles
├── INVENTORY_DESIGN.md          # Stock ledger and weighted average workflows
├── BOM_PRODUCTION_DESIGN.md     # BOM, production runs, wastage, and variance calculations
├── BENCHMARK_ANALYSIS.md        # Section 5 benchmark walkthrough and verified calculations
├── DESIGN_NOTE.md               # Architecture and design rationale
├── DEMO_VIDEO_SCRIPT.md         # End-to-end demonstration script
├── backend/
│   ├── Dockerfile
│   ├── pom.xml
│   └── src/
│       ├── main/java/com/factory/orderaudit/
│       │   ├── audit/ auth/ bom/ common/ config/ costing/ customer/ exception/
│       │   ├── inventory/ invoice/ payment/ pricing/ product/ production/
│       │   └── purchase/ reports/ sales/ security/ supplier/ user/
│       ├── main/resources/
│       │   ├── application.yml
│       │   ├── application-dev.yml
│       │   ├── application-prod.yml
│       │   └── db/migration/
│       │       ├── V1__init_schema.sql
│       │       ├── V2__seed_reference_data.sql
│       │       └── V3__audit_corrections.sql
│       └── test/
└── frontend/
    ├── .env.example             # Frontend-only environment template
    ├── Dockerfile
    ├── nginx.conf
    ├── package.json
    ├── package-lock.json
    ├── vite.config.ts
    └── src/
        ├── api/ components/ contexts/ features/ layouts/ pages/ routes/ types/ utils/
        └── App.tsx
```

---

## 5. PostgreSQL Setup

Create a dedicated PostgreSQL 15+ user and database matching your `.env` settings:

```sql
CREATE USER order_audit_user WITH PASSWORD 'your_strong_password';
CREATE DATABASE order_audit_db OWNER order_audit_user;
```

Verify connectivity with `psql`:

```bash
psql -h localhost -U order_audit_user -d order_audit_db
```

---

## 6. Environment Variable Configuration

Secrets and database passwords are **not hardcoded** in Spring profiles or `docker-compose.yml`. The backend validates required configuration on startup via `StartupEnvValidator` and fails fast with a clear error message if required variables are missing.

Copy the root template before starting locally or with Docker:

```bash
cp .env.example .env
```

Edit `.env` and set your real database password (and strong `JWT_SECRET` in production):

| Variable | Description | Default / Example |
| --- | --- | --- |
| `POSTGRES_DB` | PostgreSQL database name (Docker Compose) | `order_audit_db` |
| `POSTGRES_USER` | PostgreSQL user (Docker Compose) | `order_audit_user` |
| `POSTGRES_PASSWORD` | PostgreSQL password (required by Docker Compose) | `change_me_strong_password` |
| `SPRING_PROFILES_ACTIVE` | Active Spring profile (`dev` or `prod`) | `dev` |
| `SPRING_DATASOURCE_URL` | JDBC URL (required at backend startup) | `jdbc:postgresql://localhost:5432/order_audit_db` |
| `SPRING_DATASOURCE_USERNAME` | DB username (required at backend startup) | `order_audit_user` |
| `SPRING_DATASOURCE_PASSWORD` | DB password (required at backend startup) | `change_me_strong_password` |
| `JWT_SECRET` | HMAC signing key, minimum 32 characters (required) | Strong random secret (`>= 32` chars) |
| `JWT_EXPIRATION_MS` | JWT expiry in milliseconds | `86400000` |
| `APP_SEED_DEMO_USERS` | Seed demo role accounts (`dev` profile only) | `true` (`false` in `prod`) |
| `APP_SEED_BENCHMARK` | Seed Section 5 master data (`dev` profile only) | `true` (`false` in `prod`) |
| `APP_DEMO_PASSWORD` | Password for seeded dev accounts (required when `APP_SEED_DEMO_USERS=true`) | `Password@123` |
| `CORS_ALLOWED_ORIGINS` | Allowed browser origins | `http://localhost:5173,http://localhost:3000` |
| `VITE_API_BASE_URL` | Frontend API base URL (`frontend/.env.example` also available) | `http://localhost:8080/api` |

> **Note:** Spring Boot automatically imports root `.env` (`spring.config.import: optional:file:.env[.properties],optional:file:../.env[.properties]`), and `frontend/vite.config.ts` loads root `.env` automatically when present. You can also export variables directly in your shell.

---

## 7. Backend Startup Instructions

Ensure `.env` exists (or environment variables are exported) and PostgreSQL is running, then run with JDK 21:

```bash
cd backend
mvn spring-boot:run
```

On Windows PowerShell, if your default `java` on `PATH` is not JDK 21:

```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-21.0.11"
cd backend
mvn spring-boot:run
```

Backend API runs on `http://localhost:8080`.

---

## 8. Frontend Startup Instructions

```bash
cd frontend
npm install
npm run dev
```

Frontend UI runs on `http://localhost:5173` (proxying `/api` to `http://localhost:8080` in dev mode unless overridden by `VITE_API_BASE_URL`).

Production verification commands:

```bash
cd frontend
npx tsc --noEmit
npm run build
```

---

## 9. Docker Startup Instructions

1. Create `.env` from `.env.example` and replace `POSTGRES_PASSWORD`, `SPRING_DATASOURCE_PASSWORD`, and `JWT_SECRET` as needed:
   ```bash
   cp .env.example .env
   ```
2. Build and start PostgreSQL, Spring Boot backend, and Nginx frontend:
   ```bash
   docker compose up --build
   ```
- Frontend UI: `http://localhost:5173`
- Backend API: `http://localhost:8080`
- Swagger / OpenAPI UI: `http://localhost:8080/swagger-ui.html`

---

## 10. Database Migration Instructions

Schema changes are managed strictly by **Flyway** (`spring.flyway.enabled=true`) while Hibernate runs with `spring.jpa.hibernate.ddl-auto=validate`:

- `backend/src/main/resources/db/migration/V1__init_schema.sql` — core ERP schema, foreign keys, constraints, indexes
- `backend/src/main/resources/db/migration/V2__seed_reference_data.sql` — roles, initial reference records
- `backend/src/main/resources/db/migration/V3__audit_corrections.sql` — `invoice_sequences` atomic FY numbering, ledger immutability trigger (`trg_stock_ledger_immutable`), and audit hardening
- `backend/src/main/resources/db/migration/V4__security_audit_corrections.sql` — JWT token-version invalidation support
- `backend/src/main/resources/db/migration/V5__user_account_lock_status.sql` — independent user `account_locked` status
- `backend/src/main/resources/db/migration/V6__phase4_master_data.sql` — Phase 4 customer, supplier, product, pack-size, and pricing enhancements
- `backend/src/main/resources/db/migration/V7__phase5_purchase_inventory.sql` — Phase 5 purchase invoice/receipt tracking, `base_quantity`, and audited adjustment `reason_code`
- `backend/src/main/resources/db/migration/V8__phase6_bom_management.sql` — Phase 6 BOM codes, pack-size scoping, status lifecycle, `base_qty`, and single-active-version unique index
- `backend/src/main/resources/db/migration/V9__phase7_production_management.sql` — Phase 7 production BOM snapshots, planned/actual/returned material fields, timestamps, and output snapshots

Migrations execute automatically in version order (`V1 → V9`) whenever the backend starts against PostgreSQL. On a clean database with `dev` profile enabled, `UserSeeder` and `BenchmarkDataSeeder` execute after Flyway completes.

---

## 11. API Documentation & Phase 6 BOM Endpoints

When the backend is running:

- **Swagger UI:** `http://localhost:8080/swagger-ui.html`
- **OpenAPI JSON Spec:** `http://localhost:8080/api-docs`

Key Phase 6 BOM Management endpoints (`/api/boms`):
- `GET /api/boms?productId=&status=&search=` — filterable BOM list (`ADMIN`, `PRODUCTION_SUPERVISOR`, `OWNER`, `ACCOUNTANT_AUDITOR`)
- `GET /api/boms/{id}`, `GET /api/boms/product/{productId}`, `GET /api/boms/{id}/versions`, `GET /api/boms/{id}/compare/{otherId}`
- `POST /api/boms/{id}/calculate` (or `GET /api/boms/{id}/calculate?requestedOutputQty=`) — read-only scaled material estimate
- `POST /api/boms`, `PUT /api/boms/{id}` (drafts only), `POST /api/boms/{id}/create-version`, `POST /api/boms/{id}/activate`, `POST /api/boms/{id}/deactivate`, `PATCH /api/boms/{id}/active` (`ADMIN`, `PRODUCTION_SUPERVISOR`)

Key Phase 7 Production Management endpoints (`/api/production` and `/api/production-runs`):
- `GET /api/production?fromDate=&toDate=&productId=&packSizeId=&supervisorId=&status=&search=` — filtered production history (`ADMIN`, `PRODUCTION_SUPERVISOR`, `OWNER`, `ACCOUNTANT_AUDITOR`)
- `GET /api/production/{id}`, `GET /api/production/{id}/availability`, `GET /api/production/{id}/variance`, `GET /api/production/{id}/ledger`
- `POST /api/production`, `PUT /api/production/{id}`, `POST /api/production/{id}/start`, `PUT /api/production/{id}/materials/actual`, `PUT /api/production/{id}/output`, `POST /api/production/{id}/complete`, `POST /api/production/{id}/cancel` (`ADMIN`, `PRODUCTION_SUPERVISOR`)

---

## 12. Troubleshooting Common Setup Issues

1. **`Missing or invalid required startup configuration` on backend boot:**
   - Ensure `.env` exists at the repository root (copied from `.env.example`) or `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`, `JWT_SECRET` (minimum 32 chars), and `APP_DEMO_PASSWORD` (if `APP_SEED_DEMO_USERS=true`) are exported in your shell.
2. **Production profile rejects `JWT_SECRET`:**
   - When `SPRING_PROFILES_ACTIVE=prod`, placeholder values containing `dev-only`, `change-in-production`, `test-only`, or `replace-with` are rejected at startup. Supply a randomly generated secret of at least 32 characters.
3. **Maven fails due to wrong Java version (`class file version` / compiler release error):**
   - Verify `java -version` reports **Java 21**. On Windows, set `$env:JAVA_HOME` to your JDK 21 installation directory before running `mvn`.
4. **PostgreSQL authentication failure (`FATAL: password authentication failed`):**
   - Confirm `SPRING_DATASOURCE_USERNAME` and `SPRING_DATASOURCE_PASSWORD` in `.env` match the PostgreSQL user created in Section 5 and that PostgreSQL is listening on port `5432`.
5. **Hibernate `Schema-validation` failure (`ddl-auto=validate`):**
   - Do not manually edit database tables out-of-band. Ensure Flyway is enabled (`spring.flyway.enabled=true`) and run against a fresh or cleanly migrated database.
6. **Frontend cannot reach backend (`Network Error` or CORS error):**
   - Confirm backend is running on port `8080`, `VITE_API_BASE_URL` points to `http://localhost:8080/api` (or `/api` with Vite dev proxy), and `http://localhost:5173` is listed in `CORS_ALLOWED_ORIGINS`.

---

## Implemented Scope (vs. Problem Statement Section 6)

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

## Role Credentials & Profile Behavior (`dev` vs `prod`)

Demo accounts and Section 5 benchmark master data are **restricted to `dev` / `demo` / `test` Spring profiles** (`@Profile({"dev", "demo", "test"})` in `UserSeeder` and `BenchmarkDataSeeder`).
- **Production (`SPRING_PROFILES_ACTIVE=prod`):** Demo seeding is disabled (`app.seed.demo-users=false`, `app.seed.benchmark=false`), and `JWT_SECRET` must be supplied as a strong external secret (`>= 32` characters).
- **Development / Demo (`SPRING_PROFILES_ACTIVE=dev`):** Seeds the accounts below using `APP_DEMO_PASSWORD` (set in `.env`):

| Role | Username | Purpose |
| --- | --- | --- |
| `SALESMAN` | `salesman_a` | Field orders for assigned customer **Retailer A** (Tamil Nadu) |
| `SALESMAN` | `salesman_b` | Field orders for assigned customer **Distributor B** (Karnataka) |
| `ADMIN` | `admin` | Order approval, customer/product/purchase management, GST invoices, dispatch, payments |
| `PRODUCTION_SUPERVISOR` | `supervisor` | BOM recipes, material issue, production run output/wastage, run expenses |
| `ACCOUNTANT_AUDITOR` | `auditor` | Strictly read-only access to all registers, GST summary, ledgers, audit trail, exports |
| `OWNER` | `owner` | Executive KPIs, variance alerts, cost per packet, receivables |

---

## Running Automated Tests

All backend tests run against an isolated in-process PostgreSQL engine (`io.zonky.test:embedded-postgres`) with full Flyway migrations:

```bash
cd backend
mvn test
```

Tests include:
- `StartupEnvValidatorTest` — fails cleanly when required env vars (`SPRING_DATASOURCE_*`, `JWT_SECRET`, `APP_DEMO_PASSWORD`) are missing
- `AuthControllerIntegrationTest` — JWT login, invalid credentials, unauthenticated 401, RBAC 403 enforcement
- `SalesmanAuthorizationIntegrationTest` — cross-salesman isolation on customer detail, pricing, order creation, invoices, and PDF downloads
- `AccountingConcurrencyIntegrationTest` — concurrent payment allocation (`PESSIMISTIC_WRITE` lock) & concurrent atomic financial-year invoice numbering (`invoice_sequences`)
- `InventoryCorrectnessIntegrationTest` — `oldValue - totalCost` weighted average precision, adjustments, duplicate opening guard, reconciliation detection/correction, and DB-level `trg_stock_ledger_immutable` enforcement
- `PurchaseAndInventoryIntegrationTest` — purchase lifecycle, unit conversion, reversal, concurrent double-receive/multi-PO protection, low-stock alerts, and Phase 5 RBAC
- `BomManagementIntegrationTest` — benchmark Murukku 200g BOM, 400-packet read-only scaling (`80 kg`, `20 L`, `2.4 kg`, `400`, `20`), version cloning & comparison, concurrent activation locking, validations, audit events, and 5-role RBAC
- `ProductionManagementIntegrationTest` — Phase 7 production lifecycle (`DRAFT`/`PLANNED` -> `IN_PROGRESS` -> `COMPLETED` / `CANCELLED`), availability checks, shortage rollback, actuals/returns/damaged reconciliation without double-decrement, rejected output exclusion, exact benchmark balances (`120 kg`, `19.5 L`, `3.8 kg`, `306`, `21`, `238 pkts`), variance tolerance (`-6%` yield, `+5%` oil), concurrency safety, and 5-role RBAC
- `PackagingAndPackSizeIntegrationTest` — BOM-driven packaging consumption without hard-coded names and multi-pack-size (`500 g` vs `200 g`) isolated finished-goods stock sharing a base BOM
- `UnitConversionServiceTest` & `JwtServiceProdValidationTest` — unit conversions, incompatible unit rejection, and `prod` JWT secret enforcement
- `ConcurrencyAndIntegrityIntegrationTest` — multi-threaded concurrent dispatch protection using `PESSIMISTIC_WRITE` lock
- `BenchmarkScenarioIntegrationTest` — end-to-end automated execution of all 9 steps of Section 5

---

## Section 5 Benchmark Results & Costing Assumptions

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

## Known Limitations
1. GST Summary maps outward invoices into GSTR-1 / GSTR-3B categories for internal audit preparation; live GSTN/NIC e-Invoice & e-Way Bill API submission is intentionally out of scope.
2. Tally XML export is not included; auditor-ready CSV, Excel (`.xlsx`), and PDF exports are provided for all 16 reports.
3. Production overheads are entered directly per production run rather than pooled monthly across indirect factory overhead accounts.
