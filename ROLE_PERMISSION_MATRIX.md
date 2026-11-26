# Role Permission Matrix (RBAC)

Authorization is enforced in two layers:
1. **Backend (Authoritative):** Spring Security stateless JWT filter (`JwtAuthenticationFilter` verifying signature, expiry, and live `UserDetails` active/enabled status from PostgreSQL) + `@PreAuthorize` annotations on every controller endpoint, plus service-layer row scoping in `CustomerService`, `SalesOrderService`, `InvoiceService`, and `UserService`.
2. **Frontend (UX Guard):** `AuthContext` verifies active tokens via `GET /api/auth/me` (never trusting tampered `localStorage` role state), `ProtectedRoute` route guards redirect unauthenticated/unauthorized users, and `AppLayout.tsx` filters navigation by role.

**Role Legend:** `SALESMAN` | `ADMIN` | `PRODUCTION_SUPERVISOR` | `ACCOUNTANT_AUDITOR` | `OWNER`

---

## 1. Functional Capability Matrix

| Module / Action | SALESMAN | ADMIN | PRODUCTION_SUPERVISOR | ACCOUNTANT_AUDITOR | OWNER |
| --- | :---: | :---: | :---: | :---: | :---: |
| **Login (`POST /api/auth/login`), Profile (`/api/auth/me`), Logout (`/api/auth/logout`), Own Password (`/api/auth/change-password`)** | ✅ | ✅ | ✅ | ✅ | ✅ |
| **List Users (`GET /api/users`)** | ❌ | ✅ | ❌ | ✅ (RO) | ✅ (RO) |
| **Manage Users, Roles, Status & Passwords (`POST/PATCH/PUT /api/users/**`)** | ❌ | ✅ (Non-OWNER accounts) | ❌ | ❌ | ✅ (All accounts) |
| **View Customers (`GET /api/customers`)** | ✅ (Assigned only) | ✅ (All) | ❌ | ✅ (Read-only for receivables/audit) | ✅ (All) |
| **Create / Update Customers & Custom Prices** | ❌ | ✅ | ❌ | ❌ | ❌ |
| **View Products, Prices & Units (`/api/products`, `/api/units`)** | ✅ | ✅ | ✅ | ✅ | ✅ |
| **Create / Update Products, Pack Sizes & Product Prices** | ❌ | ✅ | ❌ | ❌ | ❌ |
| **View Suppliers (`/api/suppliers`)** | ❌ | ✅ | ✅ | ✅ (RO) | ✅ (RO) |
| **Create Suppliers** | ❌ | ✅ | ❌ | ❌ | ❌ |
| **View Purchases (`/api/purchases`)** | ❌ | ✅ | ✅ (RO) | ✅ (RO) | ✅ (RO) |
| **Create, Edit Draft, Receive, Cancel & Reverse Purchases** | ❌ | ✅ | ❌ | ❌ | ❌ |
| **View Inventory Summary, Item Details, Alerts, Reconciliation & Stock Ledger** | ❌ | ✅ | ✅ (RO) | ✅ (RO) | ✅ (RO) |
| **Create Inventory Items, Opening Stock, Adjustments & Reconcile Discrepancies** | ❌ | ✅ | ❌ | ❌ | ❌ |
| **View BOM Versions, History, Comparison & Read-Only Scaling Calculator** | ❌ | ✅ | ✅ | ✅ (RO) | ✅ (RO) |
| **Create / Edit Draft BOM, Create Version, Activate & Deactivate Versions** | ❌ | ✅ | ✅ | ❌ | ❌ |
| **View Production Runs, Availability, Variance & Ledger (`/api/production/**`, `/api/production-runs/**`)** | ❌ | ✅ | ✅ | ✅ (RO) | ✅ (RO) |
| **Create/Edit Draft Run, Start Production, Record Actuals/Output, Complete, Cancel** | ❌ | ✅ | ✅ | ❌ | ❌ |
| **View Costing & Cost per Packet (`/api/costing`)** | ❌ | ✅ | ✅ | ✅ (RO) | ✅ (RO) |
| **Create Sales Order (`POST /api/orders`)** | ✅ (Assigned customers only) | ✅ | ❌ | ❌ | ❌ |
| **View Sales Orders (`GET /api/orders`)** | ✅ (Own only) | ✅ (All) | ❌ | ✅ (RO) | ✅ (RO) |
| **Edit Order Before Approval, Approve / Reject** | ❌ | ✅ | ❌ | ❌ | ❌ |
| **View GST Invoices & Download PDF (`/api/invoices`)** | ✅ (Own orders / assigned customers) | ✅ | ❌ | ✅ (RO/PDF) | ✅ (RO/PDF) |
| **Generate Invoice, Record Dispatch, Issue Credit Note** | ❌ | ✅ | ❌ | ❌ | ❌ |
| **View Payments & Receivables Ageing (`/api/payments`)** | ❌ | ✅ | ❌ | ✅ (RO) | ✅ (RO) |
| **Record & Allocate Customer Payments** | ❌ | ✅ | ❌ | ❌ | ❌ |
| **Salesman Summary (`/api/reports/salesman-summary`)** | ✅ (Own) | ✅ | ❌ | ❌ | ✅ |
| **Executive Dashboard, 16 Reports & CSV/XLSX/PDF Exports** | ❌ | ✅ | ✅ | ✅ (RO) | ✅ |
| **View Audit Trail (`/api/audit-logs`)** | ❌ | ✅ | ❌ | ✅ (RO) | ✅ |

*(RO = Strictly Read-Only; state-changing `POST`/`PUT`/`PATCH` business transaction endpoints return HTTP `403 Forbidden` for `ACCOUNTANT_AUDITOR` and `OWNER`.)*

---

## 2. Exact Controller Enforcement Map

| Controller | Endpoint Pattern | `@PreAuthorize` Rule |
| --- | --- | --- |
| `AuthController` | `POST /api/auth/login`, `GET /api/health` | Public (`permitAll`) |
| `AuthController` | `GET /api/auth/me`, `POST /api/auth/logout`, `POST /api/auth/change-password` | Authenticated |
| `UserController` | `GET /api/users` | `hasAnyRole('ADMIN','OWNER','ACCOUNTANT_AUDITOR')` |
| `UserController` | `POST /api/users`, `PATCH /{id}/status`, `PUT /{id}/roles`, `POST /{id}/reset-password` | `hasAnyRole('ADMIN','OWNER')` (`UserService` restricts `OWNER` management & role escalation to `OWNER` and blocks self-role/self-deactivation) |
| `CustomerController` | `GET /api/customers`, `/{id}`, `/{id}/prices`, `/{customerId}/price/{productId}` | `hasAnyRole('SALESMAN','ADMIN','OWNER','ACCOUNTANT_AUDITOR')` (`CustomerService` enforces `SALESMAN` assigned-customer ownership) |
| `CustomerController` | `POST/PUT /api/customers/**`, `PATCH /{id}/status`, `PATCH /prices/{priceId}/status` | `hasRole('ADMIN')` |
| `ProductController` | `GET /api/products/**`, `GET /api/units` | Authenticated (all 5 roles) |
| `ProductController` | `POST/PUT/PATCH /api/products/**` (incl. `/status`, `/pack-sizes/**`, `/prices/**`) | `hasRole('ADMIN')` |
| `SupplierController` | `GET /api/suppliers/**` | `hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')` |
| `SupplierController` | `POST /api/suppliers`, `PUT /api/suppliers/{id}`, `PATCH /api/suppliers/{id}/status` | `hasRole('ADMIN')` |
| `PurchaseController` | `GET /api/purchases/**` | `hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')` |
| `PurchaseController` | `POST /api/purchases`, `PUT /{id}`, `POST /{id}/receive`, `/{id}/cancel`, `/{id}/reverse` | `hasRole('ADMIN')` |
| `InventoryController` | `GET /api/inventory/items/**`, `/summary`, `/alerts`, `/ledger`, `/reconciliation` | `hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')` |
| `InventoryController` | `POST /api/inventory/items`, `/opening-stock`, `/adjustments`, `/reconcile/{itemId}` | `hasRole('ADMIN')` |
| `BomController` | `GET /api/boms/**`, `POST /api/boms/{id}/calculate` (read-only) | `hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')` |
| `BomController` | `POST /api/boms`, `PUT /{id}`, `POST /{id}/create-version`, `.../activate`, `.../deactivate`, `PATCH /{id}/active` | `hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR')` |
| `ProductionController` | `GET /api/production/**`, `/api/production-runs/**` (`availability`, `variance`, `ledger`) | `hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')` |
| `ProductionController` | `POST/PUT /api/production/**`, `/api/production-runs/**` (`start`, `materials/actual`, `output`, `complete`, `cancel`) | `hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR')` |
| `CostingController` | `GET /api/costing/**` | `hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')` |
| `SalesOrderController` | `GET /api/orders/**` | `hasAnyRole('SALESMAN','ADMIN','OWNER','ACCOUNTANT_AUDITOR')` (service restricts `SALESMAN` to own orders) |
| `SalesOrderController` | `POST /api/orders` | `hasAnyRole('SALESMAN','ADMIN')` (`SALESMAN` restricted to assigned customers) |
| `SalesOrderController` | `PUT /api/orders/{id}`, `POST .../approve`, `.../reject` | `hasRole('ADMIN')` |
| `InvoiceController` | `GET /api/invoices/**` | `hasAnyRole('ADMIN','OWNER','ACCOUNTANT_AUDITOR','SALESMAN')` (`InvoiceService` restricts `SALESMAN` to own orders / assigned customers) |
| `InvoiceController` | `POST /api/invoices`, `.../dispatch`, `.../credit-note` | `hasRole('ADMIN')` |
| `PaymentController` | `GET /api/payments/**` | `hasAnyRole('ADMIN','OWNER','ACCOUNTANT_AUDITOR')` |
| `PaymentController` | `POST /api/payments` | `hasRole('ADMIN')` |
| `ReportController` | `GET /api/reports/salesman-summary` | `hasAnyRole('SALESMAN','ADMIN','OWNER')` |
| `ReportController` | `GET /api/reports/dashboard`, `/{reportKey}`, `/{reportKey}/export` | `hasAnyRole('ADMIN','OWNER','ACCOUNTANT_AUDITOR','PRODUCTION_SUPERVISOR')` |
| `AuditController` | `GET /api/audit-logs` | `hasAnyRole('ADMIN','ACCOUNTANT_AUDITOR','OWNER')` |
