# Role Permission Matrix (RBAC)

Authorization is enforced in two layers:
1. **Backend (Authoritative):** Spring Security stateless JWT filter + `@PreAuthorize` annotations on every controller endpoint, plus service-layer row scoping in `CustomerService` and `SalesOrderService`.
2. **Frontend (UX Guard):** `ProtectedRoute` route guards and role-filtered sidebar navigation in `AppLayout.tsx`.

**Role Legend:** `SALESMAN` | `ADMIN` | `PRODUCTION_SUPERVISOR` | `ACCOUNTANT_AUDITOR` | `OWNER`

---

## 1. Functional Capability Matrix

| Module / Action | SALESMAN | ADMIN | PRODUCTION_SUPERVISOR | ACCOUNTANT_AUDITOR | OWNER |
| --- | :---: | :---: | :---: | :---: | :---: |
| **Login & Profile (`/api/auth/login`, `/api/auth/me`)** | ✅ | ✅ | ✅ | ✅ | ✅ |
| **List Users (`/api/users`)** | ❌ | ✅ | ❌ | ✅ (RO) | ✅ (RO) |
| **View Customers (`/api/customers`)** | ✅ (Assigned only) | ✅ (All) | ❌ | ❌ | ✅ (All) |
| **Create / Update Customers & Custom Prices** | ❌ | ✅ | ❌ | ❌ | ❌ |
| **View Products, Prices & Units (`/api/products`, `/api/units`)** | ✅ | ✅ | ✅ | ✅ | ✅ |
| **Create / Update Products & Product Prices** | ❌ | ✅ | ❌ | ❌ | ❌ |
| **View Suppliers (`/api/suppliers`)** | ❌ | ✅ | ✅ | ✅ (RO) | ✅ (RO) |
| **Create Suppliers** | ❌ | ✅ | ❌ | ❌ | ❌ |
| **View Purchases (`/api/purchases`)** | ❌ | ✅ | ✅ | ✅ (RO) | ✅ (RO) |
| **Create & Receive Purchases** | ❌ | ✅ | ✅ | ❌ | ❌ |
| **View Inventory Summary, Alerts & Stock Ledger** | ❌ | ✅ | ✅ | ✅ (RO) | ✅ (RO) |
| **Create Inventory Items & Stock Adjustments** | ❌ | ✅ | ✅ | ❌ | ❌ |
| **View BOM Versions (`/api/boms`)** | ❌ | ✅ | ✅ | ✅ (RO) | ✅ (RO) |
| **Create / Activate / Deactivate BOM Versions** | ❌ | ✅ | ✅ | ❌ | ❌ |
| **View Production Runs (`/api/production-runs`)** | ❌ | ✅ | ✅ | ✅ (RO) | ✅ (RO) |
| **Create Run, Issue Materials, Post Output, Add Expenses** | ❌ | ✅ | ✅ | ❌ | ❌ |
| **View Costing & Cost per Packet (`/api/costing`)** | ❌ | ✅ | ✅ | ✅ (RO) | ✅ (RO) |
| **Create Sales Order (`POST /api/orders`)** | ✅ | ✅ | ❌ | ❌ | ❌ |
| **View Sales Orders (`GET /api/orders`)** | ✅ (Own only) | ✅ (All) | ❌ | ✅ (RO) | ✅ (RO) |
| **Edit Order Before Approval, Approve / Reject** | ❌ | ✅ | ❌ | ❌ | ❌ |
| **View GST Invoices & Download PDF (`/api/invoices`)** | ✅ (Read/PDF) | ✅ | ❌ | ✅ (RO/PDF) | ✅ (RO/PDF) |
| **Generate Invoice, Record Dispatch, Issue Credit Note** | ❌ | ✅ | ❌ | ❌ | ❌ |
| **View Payments & Receivables Ageing (`/api/payments`)** | ❌ | ✅ | ❌ | ✅ (RO) | ✅ (RO) |
| **Record & Allocate Customer Payments** | ❌ | ✅ | ❌ | ❌ | ❌ |
| **Salesman Summary (`/api/reports/salesman-summary`)** | ✅ (Own) | ✅ | ❌ | ❌ | ✅ |
| **Executive Dashboard, 16 Reports & CSV/XLSX/PDF Exports** | ❌ | ✅ | ✅ | ✅ (RO) | ✅ |
| **View Audit Trail (`/api/audit-logs`)** | ❌ | ✅ | ❌ | ✅ (RO) | ✅ |

*(RO = Strictly Read-Only; all state-changing `POST`/`PUT`/`PATCH` endpoints return HTTP `403 Forbidden` for `ACCOUNTANT_AUDITOR` and `OWNER`.)*

---

## 2. Exact Controller Enforcement Map

| Controller | Endpoint Pattern | `@PreAuthorize` Rule |
| --- | --- | --- |
| `UserController` | `GET /api/users` | `hasAnyRole('ADMIN','OWNER','ACCOUNTANT_AUDITOR')` |
| `CustomerController` | `GET /api/customers/**` | Authenticated (service scopes `SALESMAN` to `assignedSalesmanId`) |
| `CustomerController` | `POST/PUT /api/customers/**` | `hasRole('ADMIN')` |
| `ProductController` | `GET /api/products/**`, `GET /api/units` | Authenticated |
| `ProductController` | `POST/PUT /api/products/**` | `hasRole('ADMIN')` |
| `SupplierController` | `GET /api/suppliers/**` | `hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')` |
| `SupplierController` | `POST /api/suppliers` | `hasRole('ADMIN')` |
| `PurchaseController` | `GET /api/purchases/**` | `hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')` |
| `PurchaseController` | `POST /api/purchases/**` | `hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR')` |
| `InventoryController` | `GET /api/inventory/**` | Authenticated |
| `InventoryController` | `POST /api/inventory/items`, `/adjustments` | `hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR')` |
| `BomController` | `GET /api/boms/**` | Authenticated |
| `BomController` | `POST /api/boms`, `PATCH /api/boms/{id}/active` | `hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR')` |
| `ProductionController` | `GET /api/production-runs/**` | `hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')` |
| `ProductionController` | `POST /api/production-runs/**` | `hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR')` |
| `CostingController` | `GET /api/costing/**` | `hasAnyRole('ADMIN','PRODUCTION_SUPERVISOR','ACCOUNTANT_AUDITOR','OWNER')` |
| `SalesOrderController` | `GET /api/orders/**` | `hasAnyRole('SALESMAN','ADMIN','OWNER','ACCOUNTANT_AUDITOR')` (service restricts `SALESMAN` to own orders) |
| `SalesOrderController` | `POST /api/orders` | `hasAnyRole('SALESMAN','ADMIN')` |
| `SalesOrderController` | `PUT /api/orders/{id}`, `POST .../approve`, `.../reject` | `hasRole('ADMIN')` |
| `InvoiceController` | `GET /api/invoices/**` | `hasAnyRole('ADMIN','OWNER','ACCOUNTANT_AUDITOR','SALESMAN')` |
| `InvoiceController` | `POST /api/invoices`, `.../dispatch`, `.../credit-note` | `hasRole('ADMIN')` |
| `PaymentController` | `GET /api/payments/**` | `hasAnyRole('ADMIN','OWNER','ACCOUNTANT_AUDITOR')` |
| `PaymentController` | `POST /api/payments` | `hasRole('ADMIN')` |
| `ReportController` | `GET /api/reports/salesman-summary` | `hasAnyRole('SALESMAN','ADMIN','OWNER')` |
| `ReportController` | `GET /api/reports/dashboard`, `/{reportKey}`, `/{reportKey}/export` | `hasAnyRole('ADMIN','OWNER','ACCOUNTANT_AUDITOR','PRODUCTION_SUPERVISOR')` |
| `AuditController` | `GET /api/audit-logs` | `hasAnyRole('ADMIN','ACCOUNTANT_AUDITOR','OWNER')` |
