# Order-to-Audit Manufacturing ERP System (Local Execution Guide)

**NIT Tiruchirappalli — Centre for Digital Infrastructure (Winter Internship 2026)**

---

## 1. Project Overview

An integrated modular-monolithic manufacturing ERP built for a small-scale South Indian packaged snacks manufacturer (**Cauvery Traditional Snacks Pvt. Ltd.**, Tamil Nadu, India) designed to run **locally on a developer workstation**. Transactions flow end-to-end across:

**Purchases → Inventory Ledger → Versioned BOM & Production Runs → Costing → Mobile Field Sales Orders → Admin Verification → GST Invoicing & OpenPDF → Partial/Full Dispatch → Audit Trail & Reports**

Key capabilities implemented through Phase 8 (plus existing master data, purchasing, costing, payment, and reporting modules):
- Strict 5-role RBAC + service-layer row scoping and cross-salesman IDOR protection (`SALESMAN`, `ADMIN`, `PRODUCTION_SUPERVISOR`, `ACCOUNTANT_AUDITOR`, `OWNER`).
- Append-only `stock_ledger` (enforced by PostgreSQL trigger `trg_stock_ledger_immutable`), weighted average receipts, and zero-drift carrying-value consumption.
- Versioned BOMs, multi-pack-size stock isolation (`200 g` vs `500 g`), and two-stage production runs with `3%` variance tolerance alerts.
- Sales order `DRAFT` → `SUBMITTED` → `APPROVED` / `REJECTED` lifecycle, user-scoped idempotency protection, aggregated duplicate-line stock validation, centralized intra/inter-state GST (`CGST + SGST` vs `IGST`), concurrency-safe April–March FY invoice numbering (`INV/2026-27/0001`), immutable invoice snapshots, OpenPDF invoice generation, partial/full `DRAFT` → `CONFIRMED` dispatches, and financial-only post-dispatch credit notes.

---

## 2. Technology Stack & Repository Structure

- **Backend:** Java 21, Spring Boot 3.5.0, Spring Web, Spring Data JPA (`ddl-auto=validate`), Spring Security (JWT + token versioning), Bean Validation, Flyway (`V1`–`V10`), PostgreSQL 15+ JDBC, OpenPDF, Apache POI, Apache Commons CSV, Springdoc OpenAPI.
- **Frontend:** React 18, TypeScript, Vite, Tailwind CSS (white/light ERP theme), React Router, Axios, React Hook Form + Zod, Recharts, Lucide React, IndexedDB (offline order queue).

```text
order-to-audit-system/
├── .env.example                 # Root local environment template (dummy placeholders)
├── README.md                    # Local setup, migration, run, test, and credential docs
├── DESIGN_NOTE.md               # Concise <= 2-page technical architecture & design note
├── DEMO_VIDEO_SCRIPT.md         # 8-minute local benchmark demo walkthrough
├── ROLE_PERMISSION_MATRIX.md    # 5-role RBAC and endpoint permissions
├── BENCHMARK_ANALYSIS.md        # Benchmark calculations and verification notes
├── backend/
│   ├── pom.xml
│   └── src/
│       ├── main/java/com/factory/orderaudit/
│       │   ├── audit/ auth/ bom/ common/ config/ costing/ customer/ exception/
│       │   ├── inventory/ invoice/ payment/ pricing/ product/ production/
│       │   └── purchase/ reports/ sales/ security/ supplier/ user/
│       ├── main/resources/
│       │   ├── application.yml, application-dev.yml, application-prod.yml
│       │   └── db/migration/V1__...sql .. V10__phase8_sales_invoice_dispatch.sql
│       └── test/java/com/factory/orderaudit/   # 17 test classes (51 automated tests)
└── frontend/
    ├── .env.example             # Frontend-only API base URL template
    ├── package.json, vite.config.ts
    └── src/                     # Features: orders, invoices, dispatches, production, bom, inventory, purchases, payments, reports
```

---

## 3. Prerequisites

| Tool | Required Version | Notes |
| --- | --- | --- |
| **Java JDK** | 21 LTS | Required (`pom.xml` targets Java 21; set `JAVA_HOME` if newer/older JDKs exist) |
| **Apache Maven** | 3.9+ | Required to build, test, and run the Spring Boot backend locally |
| **PostgreSQL** | 15+ | Local PostgreSQL server listening on `localhost:5432` |
| **Node.js & npm** | Node 20+ / npm 10+ | Required for frontend TypeScript checks, Vite dev server, and production build |

---

## 4. PostgreSQL Local Database Setup

1. Ensure your local PostgreSQL 15+ service is running on `localhost:5432`:
   ```bash
   pg_isready -h localhost -p 5432
   ```
2. Connect as your PostgreSQL superuser (`postgres`) and create a dedicated local role and database:
   ```bash
   psql -U postgres -h localhost -p 5432
   ```
   ```sql
   CREATE USER order_audit_user WITH PASSWORD 'replace-with-local-postgres-password';
   CREATE DATABASE order_audit_db OWNER order_audit_user;
   \q
   ```
3. Verify connectivity using the new application role:
   ```bash
   psql -h localhost -U order_audit_user -d order_audit_db
   ```

---

## 5. `.env.example` & Environment Configuration

All sensitive settings use dummy placeholders in [.env.example](file:///c:/Users/Lenovo/Desktop/Projects/order-to-audit-system/.env.example) and [frontend/.env.example](file:///c:/Users/Lenovo/Desktop/Projects/order-to-audit-system/frontend/.env.example). On startup, `StartupEnvValidator` validates required properties and fails fast if anything is missing or invalid.

### Backend Environment Variables (Root `.env`)

Copy the root template and replace all placeholders before starting the backend:

```bash
cp .env.example .env
```

```powershell
# Windows PowerShell
Copy-Item .env.example .env
```

| Variable | Description | Dummy Placeholder / Local Value |
| --- | --- | --- |
| `SERVER_PORT` | Backend HTTP port | `8080` |
| `SPRING_PROFILES_ACTIVE` | Active profile (`dev` enables dummy demo seeding; `prod` disables seeding) | `dev` |
| `SPRING_DATASOURCE_URL` | Local PostgreSQL JDBC URL (required) | `jdbc:postgresql://localhost:5432/order_audit_db` |
| `SPRING_DATASOURCE_USERNAME` | PostgreSQL user (required) | `order_audit_user` |
| `SPRING_DATASOURCE_PASSWORD` | PostgreSQL password (required) | `replace-with-local-postgres-password` |
| `JWT_SECRET` | HMAC-SHA key, min 32 chars (required) | `replace-with-random-jwt-secret-at-least-32-chars-long` |
| `JWT_EXPIRATION_MS` | JWT lifetime in milliseconds | `86400000` |
| `APP_SEED_DEMO_USERS` | Seed local dummy role accounts (`dev` profile only) | `true` |
| `APP_SEED_BENCHMARK` | Seed Section 5 benchmark master data (`dev` profile only) | `true` |
| `APP_DEMO_PASSWORD` | Password assigned to seeded `dev` accounts (required when `APP_SEED_DEMO_USERS=true`) | `replace-with-local-demo-password` |
| `CORS_ALLOWED_ORIGINS` | Allowed local browser origins | `http://localhost:5173,http://localhost:3000` |

> **Automatic `.env` import:** `application.yml` sets `spring.config.import: optional:file:.env[.properties],optional:file:../.env[.properties]`, so running from either repo root or `backend/` automatically loads root `.env` unless overridden by shell environment variables. When `SPRING_PROFILES_ACTIVE=prod`, `StartupEnvValidator` rejects placeholder `JWT_SECRET` values containing `replace-with`, `dev-only`, `change-in-production`, or `test-only`.

### Frontend API Base URL Configuration

`frontend/src/api/client.ts` reads `import.meta.env.VITE_API_BASE_URL || '/api'`, and `frontend/vite.config.ts` loads root `../.env` when present (otherwise `frontend/.env`), while proxying `/api` to `http://localhost:8080` during `npm run dev`:

- Copy `frontend/.env.example` to `frontend/.env` if running without root `.env`, or set `VITE_API_BASE_URL=http://localhost:8080/api` in root `.env`.
- Leave `VITE_API_BASE_URL` unset (or set to `/api`) to use Vite's built-in `/api -> http://localhost:8080` dev proxy without CORS issues.

---

## 6. Flyway Migration Instructions

Database schema changes are managed strictly by **Flyway** (`spring.flyway.enabled=true`, Hibernate `ddl-auto=validate`):

1. `V1__init_schema.sql` — Core tables, foreign keys, indexes, constraints.
2. `V2__seed_reference_data.sql` — Reference units (`kg`, `g`, `litre`, `ml`, `piece`, `packet`, `carton`) and roles.
3. `V3__audit_corrections.sql` — Atomic `invoice_sequences`, ledger immutability trigger (`trg_stock_ledger_immutable`), BOM packaging rules, pack-size FKs.
4. `V4__security_audit_corrections.sql` — User `token_version` for immediate JWT revocation.
5. `V5__user_account_lock_status.sql` — Independent `account_locked` flag.
6. `V6__phase4_master_data.sql` — Master data, pack-size, and pricing enhancements.
7. `V7__phase5_purchase_inventory.sql` — Purchase receipt tracking, `base_quantity`, adjustment reason codes.
8. `V8__phase6_bom_management.sql` — BOM codes, pack-size scoping, status lifecycle, single-active-version constraint.
9. `V9__phase7_production_management.sql` — Production BOM snapshots, actual/returned quantities, output snapshots.
10. `V10__phase8_sales_invoice_dispatch.sql` — Sales order lifecycle (`requested_delivery_date`, `dispatched_quantity`), immutable invoice snapshots (`seller_*`, `customer_*`, `fulfilment_status`), multi-shipment `dispatches`, and `dispatch_items`.

**How migrations run locally:**
- Migrations `V1` → `V10` execute **automatically in order** the first time the backend starts against `jdbc:postgresql://localhost:5432/order_audit_db`.
- After Flyway completes in `dev` profile, `UserSeeder` and `BenchmarkDataSeeder` populate initial demo accounts and Section 5 master data if the database is empty.
- Verify migration status from `backend/` using Maven Flyway plugin or PostgreSQL:
  ```bash
  mvn -B flyway:info -Dflyway.url=jdbc:postgresql://localhost:5432/order_audit_db -Dflyway.user=order_audit_user -Dflyway.password=<your_db_password>
  ```
  Or inspect applied migrations in `psql`:
  ```sql
  SELECT version, description, success FROM flyway_schema_history ORDER BY installed_rank;
  ```

---

## 7. Backend & Frontend Local Startup Commands

### Start Backend (`http://localhost:8080`)

Ensure `.env` is configured and local PostgreSQL is running, then launch with JDK 21:

**Linux / macOS:**
```bash
cd backend
mvn spring-boot:run
```

**Windows PowerShell:**
```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-21.0.11"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
cd backend
mvn spring-boot:run
```

Alternatively, run the packaged JAR directly after building:
```bash
cd backend
mvn -B package -DskipTests
java -jar target/order-to-audit-backend-1.0.0.jar
```

Verify local backend endpoints:
- Health check: `GET http://localhost:8080/api/health`
- Swagger UI: `http://localhost:8080/swagger-ui.html`
- OpenAPI JSON: `http://localhost:8080/api-docs`

### Start Frontend (`http://localhost:5173`)

In a second terminal:
```bash
cd frontend
npm install
npm run dev
```

Open **`http://localhost:5173/login`** in your browser.

---

## 8. Local Testing & Build Verification Commands

All 51 backend integration and unit tests run against an isolated embedded PostgreSQL instance (`io.zonky.test:embedded-postgres`) with full `V1`–`V10` Flyway migrations—no manual DB setup is required for tests.

### Complete Backend Test Suite (`51 tests / 17 classes`)
**Linux / macOS:**
```bash
cd backend
mvn -B test
```
**Windows PowerShell:**
```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-21.0.11"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
cd backend
mvn -B test
```

### Targeted Benchmark & Phase 8 Integration Tests
```bash
cd backend
mvn -B test -Dtest=Phase8SalesInvoiceDispatchIntegrationTest,BenchmarkScenarioIntegrationTest
```

### Frontend TypeScript & Production Build Checks
```bash
cd frontend
npx tsc --noEmit
npm run build
```

---

## 9. Dummy Test Login Credentials (`dev` Profile Only)

When running locally with `SPRING_PROFILES_ACTIVE=dev` and `APP_SEED_DEMO_USERS=true`, `UserSeeder` creates the following dummy demo accounts using whatever dummy password you configure in `.env` (`APP_DEMO_PASSWORD`):

| Role | Username | Password Source | Functional Scope |
| --- | --- | --- | --- |
| `ADMIN` | `admin` | `APP_DEMO_PASSWORD` (`.env`) | Approvals, master data, purchases, invoices, dispatches, credit notes, user management |
| `SALESMAN` | `salesman_a` | `APP_DEMO_PASSWORD` (`.env`) | Field orders, own orders & authorized invoices/dispatches for **Retailer A** (TN) |
| `SALESMAN` | `salesman_b` | `APP_DEMO_PASSWORD` (`.env`) | Field orders, own orders & authorized invoices/dispatches for **Distributor B** (KA) |
| `PRODUCTION_SUPERVISOR` | `supervisor` | `APP_DEMO_PASSWORD` (`.env`) | BOM management, production runs, material actuals, output, variances |
| `ACCOUNTANT_AUDITOR` | `auditor` | `APP_DEMO_PASSWORD` (`.env`) | Strictly read-only access to orders, invoices/PDFs, dispatches, inventory, reports, audit logs |
| `OWNER` | `owner` | `APP_DEMO_PASSWORD` (`.env`) | Read-only executive overview, dashboards, master/financial records, user oversight |

> Demo seeding is disabled when `SPRING_PROFILES_ACTIVE=prod`. Never use dummy demo credentials outside isolated local development/testing.

---

## 10. Benchmark Results Summary (Verified in Automated Tests)

- **Post-Production Stock:** Flour `120 kg`, Oil `19.5 L`, Spice `3.8 kg`, Pouches `306 pcs`, Cartons `21 pcs`, Finished Murukku 200 g `238 packets`.
- **Variances:** Oil consumption `+5.00%` (flagged `ABOVE_TOLERANCE`), Yield `-6.00%` (flagged `ABOVE_TOLERANCE`).
- **Retailer A (Tamil Nadu — Intra-state):** `150 pkts × ₹50` = Taxable `₹7,500.00` + CGST `₹187.50` + SGST `₹187.50` = **`₹7,875.00`**; confirmed dispatch leaves **`88 packets`** FG stock.
- **Distributor B (Karnataka — Inter-state):** `120 pkts` order flags **`requested: 120, available: 88, shortage: 32`**; strict approval and dispatch are blocked (`409 Conflict`, zero negative inventory); backorder IGST invoice shows `₹6,000.00 + ₹300.00 IGST = ₹6,300.00`.

---

## 11. Troubleshooting Common Local Issues

1. **`Missing or invalid required startup configuration`:** Verify root `.env` exists (copied from `.env.example`) with `SPRING_DATASOURCE_*`, a `JWT_SECRET` of at least 32 characters, and `APP_DEMO_PASSWORD` (when `APP_SEED_DEMO_USERS=true`).
2. **Wrong Java version when running Maven:** Set `JAVA_HOME` to **JDK 21** before invoking `mvn`.
3. **PostgreSQL connection/auth errors:** Confirm local PostgreSQL is running on port `5432` and `.env` credentials match `CREATE USER order_audit_user`.
4. **Hibernate `Schema-validation` error:** Do not alter tables manually; let Flyway apply `V1`–`V10` on a clean `order_audit_db` database.
5. **Frontend API/CORS errors:** Verify backend is running on `:8080` and either leave Vite proxy active or set `CORS_ALLOWED_ORIGINS=http://localhost:5173`.
6. **Known scope limitations:** Demo GSTINs/terms in `AppProperties` are non-production placeholders with no live GSTN/NIC e-Invoice integration; this setup targets **local workstation execution only** (no cloud deployment).
