# Eight-Minute Demo Walkthrough
**Order-to-Audit Manufacturing ERP — Local End-to-End Benchmark Walkthrough**

**Prerequisites:** Local PostgreSQL running with Flyway migrations (`V1`–`V10`), backend on `http://localhost:8080`, frontend on `http://localhost:5173`, `SPRING_PROFILES_ACTIVE=dev` with dummy password configured in `.env`.

---

### [0:00 – 0:45] Introduction & Opening State
- Open `http://localhost:5173/login` cleanly showing the white/light ERP layout and all 6 seeded dev role accounts (`salesman_a`, `salesman_b`, `admin`, `supervisor`, `auditor`, `owner`).
- Sign in as `admin` (using the dummy password set in `.env` `APP_DEMO_PASSWORD`).
- Open **Inventory & Ledger** to verify Section 5 benchmark opening stock:
  - Flour `100 kg @ ₹42`, Cooking Oil `30 L @ ₹140`, Spice Mix `5 kg @ ₹200`, 200 g Pouches `500 pcs @ ₹2.50`, Cartons `30 pcs @ ₹15`, Finished Murukku 200 g `50 packets`.
- Open **Bill of Materials** to show active v1 BOM for `Murukku 200 g` (`200 packets/batch`).

### [0:45 – 1:30] Purchase 60 kg Flour at ₹45/kg
- Navigate to **Purchases** → create purchase for `Trichy Agro Mills Pvt. Ltd.`: `Flour`, `60 kg`, `₹45.00`, supplier invoice ref, with immediate receipt checked.
- Open **Inventory & Ledger** → show Flour quantity `160 kg`, total carrying value `₹6,900.00`, Weighted Average Cost `₹43.1250/kg` (`₹43.13` rounded display), and immutable `PURCHASE_RECEIPT` ledger row.

### [1:30 – 3:15] Production Run, Material Issue, Output & Variances
- Sign out and sign in as `supervisor` (`PRODUCTION_SUPERVISOR`).
- Open **Production Runs** → click **New Production Run**, select `Murukku 200 g`, v1 BOM, planned quantity `200 packets` (`PLANNED`), then click **Start Production** (issues planned BOM materials into `IN_PROGRESS`).
- Click **Record Actual Materials** and enter:
  - Flour: consumed `40 kg`, returned `0`
  - Cooking Oil: consumed `10.5 L` (over-consumption `+5.00%` variance flagged above `3%` tolerance), returned `0`
  - Spice Mix: consumed `1.2 kg`, returned `0`
  - Pouches: consumed `194`, wastage/damaged `6`, returned `6`
  - Cartons: consumed `9`, returned `1`
- Click **Record Output** (`188` good packets, `0` rejected) → **Complete Production** (`COMPLETED`):
  - Highlight Yield Variance `-6.00%` (`ABOVE_TOLERANCE`).
  - Verify closing balances: Flour `120 kg`, Oil `19.5 L`, Spice `3.8 kg`, Pouches `306 pcs`, Cartons `21 pcs`, Finished Murukku `238 packets`.

### [3:15 – 4:15] Salesman A Mobile Field Order (Retailer A — Tamil Nadu)
- Toggle browser responsive mobile view (`390×844`), sign in as `salesman_a` (`/orders/new`).
- Select `Retailer A (Tamil Nadu)`, `Murukku 200 g (200 g)`, quantity `150`.
- Show backend-resolved selling price `₹50/pkt`, `CGST + SGST` supply determination (`₹7,500.00` taxable / `₹7,875.00` total), and option to **Save as Draft** or **Submit Order to Factory** (plus IndexedDB offline sync indicator).

### [4:15 – 5:15] Admin Approval, GST Invoice PDF Preview & Dispatch
- Return to desktop view and sign in as `admin`.
- Open **Sales Orders** → click **View Details** (`/orders/:id`) for Retailer A's order (`150` requested, `238` avail — OK).
- Click **Approve Order** → **Generate GST Invoice**.
- Open **GST Invoices & Billing** → **Details & PDF Preview** (`/invoices/:id`):
  - Point out sequential FY invoice `INV/2026-27/...`, `Taxable ₹7,500.00`, `CGST ₹187.50`, `SGST ₹187.50`, `Total ₹7,875.00`, and immutable snapshot fields.
  - Click **Preview PDF** (inline modal) and **Download PDF**.
- Open **Dispatches** (`/dispatches`) or click **Record Dispatch** → confirm dispatch (`TN45AB1234`): verify status transitions to `DISPATCHED`, `StockLedger` records `DISPATCH`, and FG stock drops `238 → 88 packets`.

### [5:15 – 6:15] Salesman B Order (Distributor B — Karnataka), Shortage & Partial Dispatch / Credit Note Safeguard
- Sign in as `salesman_b` → submit order for `Distributor B (Karnataka)` requesting `120 packets`.
- Sign in as `admin` → open Order Details (`/orders/:id`):
  - Highlight live Availability Check: **Requested `120`, Available `88`, Shortage `32`**, GST type **IGST**.
  - Click **Approve Order** (strict) → backend returns HTTP `409 Conflict` blocking approval on shortage.
  - Click **Approve as Backorder (Invoice Only)** → generate IGST invoice (`Taxable ₹6,000.00 + IGST ₹300.00 = ₹6,300.00`), then show that Dispatch is strictly blocked (`32-packet shortage`, zero negative inventory).

### [6:15 – 7:05] Payments & Cost per Packet (Existing Modules Overview)
- Open **Payments & Receivables** as `admin` → record `₹4,000.00` payment for Retailer A allocated to `INV/2026-27/...` (outstanding becomes `₹3,875.00`).
- Open **Production Runs** → add `Labour ₹1,200` and `Gas/Power ₹600` → open **Cost per Packet** (`₹5,855.00 / 188 = ₹31.1436/pkt` → `₹31.14`, margin `₹18.86/pkt`).

### [7:05 – 8:00] Executive Dashboard, Auditor Reports, Exports & Audit Trail
- Sign in as `owner` → show KPIs and variance alerts on **Dashboard** (strictly read-only on transactional mutations).
- Sign in as `auditor` (`ACCOUNTANT_AUDITOR`) → open **Reports & Export**, export CSV/Excel/PDF, and open **Audit Trail** (`/audit-logs`) verifying full end-to-end traceability (`ORDER_CREATED` → `ORDER_SUBMITTED` → `ORDER_APPROVED` → `INVOICE_GENERATED` → `DISPATCH_CREATED` → `DISPATCH_CONFIRMED`).
