# Demo Video Script (Max 8 Minutes)
**Order-to-Audit Manufacturing ERP — Mandatory Section 5 Benchmark Walkthrough**

---

### [0:00 – 0:45] Introduction & Opening State
- Show the architecture briefly: Spring Boot 3.5 + PostgreSQL (Flyway) + React/Tailwind UI.
- Open `http://localhost:5173/login`. Point out the 5 role accounts (`salesman_a`, `salesman_b`, `admin`, `supervisor`, `auditor`, `owner`).
- Sign in as `admin` → open **Inventory & Ledger** (`Stock Summary`) to verify Section 5 opening balances:
  - Flour: `100 kg @ ₹42`, Cooking oil: `30 L @ ₹140`, Spice mix: `5 kg @ ₹200`, 200 g pouches: `500 pcs @ ₹2.50`, Cartons: `30 pcs @ ₹15`, Finished Murukku 200 g: `50 packets`.
- Open **Bill of Materials** to show `Murukku 200 g` v1 (`1 batch = 200 packets`).

### [0:45 – 1:30] Step 1: Purchase 60 kg Flour at ₹45/kg
- Navigate to **Purchases**.
- Select supplier `Trichy Agro Mills`, material `Flour`, quantity `60 kg`, rate `₹45`, check "Receive into inventory immediately", click **Save Purchase**.
- Switch to **Inventory & Ledger** → show Flour stock is now `160 kg` and Weighted Average Cost updated to `₹43.13/kg` (`₹43.125/kg`), with a `PURCHASE_RECEIPT` entry in the Stock Ledger.

### [1:30 – 3:15] Steps 2 & 3: Production Run, Material Issue, Output & Variances
- Sign out and sign in as `supervisor` (`PRODUCTION_SUPERVISOR` role).
- Open **Production Runs** → create 1 batch of `Murukku 200 g` (Expected: `200 packets`).
- **Step 2:** Under Planned vs Actual Materials, enter `Flour: 40 kg`, `Cooking oil: 10.5 L`, `Salt and spice mix: 1.2 kg` → click **Confirm & Issue Raw Materials**.
  - Point out `Oil consumption variance = +5.00%` immediately flagged (`> 3%`).
- **Step 3:** Under Record Actual Output, enter `Good Packets: 188`, `Damaged Pouches: 6`, `Cartons Used: 9` → click **Post Production Run**.
  - Point out `Yield variance = -6.00% (Flagged)`.
  - Open **Inventory & Ledger** to show exact closing balances: Flour `120 kg`, Oil `19.5 L`, Spice `3.8 kg`, Pouches `306 pcs`, Cartons `21 pcs`, Finished Murukku `238 packets`.

### [3:15 – 4:15] Step 4: Mobile Salesman Order (Retailer A — Tamil Nadu)
- Resize browser to mobile viewport (DevTools mobile toggle) and sign in as `salesman_a`.
- On **Quick Field Order**, select `Retailer A (Tamil Nadu)`, `Murukku 200 g`, quantity `150`.
- Show live price `₹50/pkt`, `CGST + SGST` preview, and submit order (`₹7,500` taxable / `₹7,875` total).
- Mention offline PWA IndexedDB queue indicator in the header.

### [4:15 – 5:15] Step 5: Admin Approval, GST Invoice PDF & Dispatch
- Switch back to desktop viewport, sign in as `admin`.
- Open **Sales Orders** → show Retailer A order (`150 pkts`, `238 avail — OK`). Click **Approve Order** → **Generate GST Invoice**.
- Open **GST Invoices & Dispatch**:
  - Highlight `INV/2026-27/0001`: Taxable `₹7,500.00`, CGST `₹187.50`, SGST `₹187.50`, Total `₹7,875.00`.
  - Click **Download PDF** and open the generated OpenPDF Tax Invoice.
  - Click **Record Dispatch** → verify Finished Goods stock drops from `238` to `88 packets`.

### [5:15 – 6:10] Step 6: Distributor B (Karnataka) — Insufficient Stock & IGST
- Sign in on mobile view as `salesman_b` → place order for `Distributor B (Karnataka)` for `120 packets` → submit.
- Sign in as `admin` → open **Sales Orders**:
  - Point out the red insufficient-stock alert: **Available 88, Requested 120, Shortage 32 packets**, and GST type **IGST**.
  - Click **Approve Order** (strict) → show HTTP 409 shortage warning blocking approval/dispatch!
  - Optionally show "Approve as Backorder (Invoice Only)" → invoice shows `IGST ₹300` (`₹6,300` total), while clicking **Record Dispatch** is strictly blocked with `32-packet shortage`.

### [6:10 – 7:00] Steps 7 & 8: Payment Collection & Cost per Packet
- Open **Payments & Receivables** as `admin` → record `₹4,000` UPI payment from `Retailer A` allocated to `INV/2026-27/0001`.
  - Show Retailer A outstanding balance is now `₹3,875.00`.
- Sign in as `supervisor` (or `admin`) → open **Production Runs** → add `Labour: ₹1,200` and `Gas/Power: ₹600`.
  - Show updated **Cost per Packet**: Raw Material `₹3,435` + Packaging `₹620` + Labour `₹1,200` + Gas/Power `₹600` = `₹5,855 / 188 = ₹31.14/packet` (`₹31.1436`), Estimated Margin `₹18.86/packet` (`37.71%`).

### [7:00 – 8:00] Step 9: Owner Dashboard, Auditor Reports & Exports
- Sign in as `owner` → show **Executive Operations Dashboard** (KPIs, Recharts Sales & Stock Composition charts, `+5%` Oil & `-6%` Yield variance alerts).
- Sign in as `auditor` (`ACCOUNTANT_AUDITOR`, strictly read-only) → open **Reports & Export Center**:
  - Preview `Sales Register`, `GST Outward Summary (GSTR-1/3B)`, `Stock Ledger`, `Cost per Packet`, `Receivables Ageing`.
  - Export **Excel (`.xlsx`)**, **CSV**, and **PDF**, and show the **Audit Trail** log.
