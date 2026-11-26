# Mandatory Benchmark Analysis (Section 5 Verification)

**Automated Verification Test:** [BenchmarkScenarioIntegrationTest.java](file:///c:/Users/Lenovo/Desktop/Projects/order-to-audit-system/backend/src/test/java/com/factory/orderaudit/BenchmarkScenarioIntegrationTest.java)  
**Test Execution Status:** Verified end-to-end against PostgreSQL + Flyway (`mvn -B test`: 8/8 tests passing, 0 failures).

---

## 1. Opening Master Data (Seeded by `BenchmarkDataSeeder`)
- **Factory Location:** Tamil Nadu (State Code `33`, GSTIN `33AABCC1234F1Z5`)
- **Product:** `Murukku 200 g` (`MRK-200G`), HSN `19059090`, GST `5.00%`, Ex-Tax Selling Price `₹50.00/packet`, `20 packets/carton`
- **BOM v1 (`1 batch = 200 packets`):** Flour `40 kg`, Cooking oil `10 litre`, Salt & spice mix `1.2 kg`, 200 g pouch `200 piece`, Carton `10 piece`
- **Opening Stock Balances:**
  - Flour (`RM-FLOUR`): `100.0000 kg` @ `₹42.0000/kg` = `₹4,200.00`
  - Cooking oil (`RM-OIL`): `30.0000 litre` @ `₹140.0000/litre` = `₹4,200.00`
  - Salt & spice mix (`RM-SPICE`): `5.0000 kg` @ `₹200.0000/kg` = `₹1,000.00`
  - 200 g pouch (`PKG-POUCH-200G`): `500.0000 piece` @ `₹2.5000/piece` = `₹1,250.00`
  - Carton (`PKG-CARTON`): `30.0000 piece` @ `₹15.0000/piece` = `₹450.00`
  - Finished Murukku 200 g (`FG-MRK-200G`): `50.0000 packet`

---

## 2. Step-by-Step Mathematical Trace

### Step 1: Purchase 60 kg Flour at ₹45.00/kg
- Incoming value: `60 × 45.00 = ₹2,700.00`
- New Flour balance: `100 + 60 = 160.0000 kg`
- New Flour total value: `4,200.00 + 2,700.00 = ₹6,900.00`
- **Weighted Average Unit Cost:** `6,900.00 / 160 = ₹43.1250/kg`
- Ledger Entry: `PURCHASE_RECEIPT`, `+60.0000 kg`, Balance `160.0000 kg`

### Step 2: Start 1-Batch Production Run & Issue Raw Materials
- Expected output: `200 packets`
- **Flour:** Planned `40 kg`, Issued `40 kg` → Variance `0.00%` (OK)
  - Closing Flour: `160 - 40 = 120.0000 kg`
  - Cost consumed: `40 × ₹43.1250 = ₹1,725.00`
- **Cooking Oil:** Planned `10 litre`, Issued `10.5 litre`
  - Variance: `(10.5 - 10) / 10 × 100 = +5.00%` (`|+5.00%| > 3.00%` → **CONSUMPTION ALERT FLAGGED**)
  - Closing Oil: `30 - 10.5 = 19.5000 litre`
  - Cost consumed: `10.5 × ₹140.0000 = ₹1,470.00`
- **Salt & Spice Mix:** Planned `1.2 kg`, Issued `1.2 kg` → Variance `0.00%` (OK)
  - Closing Spice: `5 - 1.2 = 3.8000 kg`
  - Cost consumed: `1.2 × ₹200.0000 = ₹240.00`

### Step 3: Record Output (188 Good Packets, 6 Damaged Pouches, 9 Cartons Used)
- **Pouches (`PKG-POUCH-200G`):**
  - Good packet consumption (`PACKAGING_CONSUMPTION`): `-188 piece` (`188 × ₹2.50 = ₹470.00`)
  - Damaged pouch wastage (`PACKAGING_WASTAGE`): `-6 piece` (`6 × ₹2.50 = ₹15.00`)
  - Total deducted: `188 + 6 = 194 piece`; **Closing Pouches: `500 - 194 = 306.0000 piece`**
  - Total pouch cost: `₹485.00`; Variance vs 200 planned: `-3.00%` (within 3% tolerance)
- **Cartons (`PKG-CARTON`):**
  - Cartons consumed (`PACKAGING_CONSUMPTION`): `-9 piece` (`9 × ₹15.00 = ₹135.00`)
  - **Closing Cartons: `30 - 9 = 21.0000 piece`**
- **Finished Goods (`FG-MRK-200G`):**
  - Good output received (`PRODUCTION_OUTPUT`): `+188 packet` (damaged pouches NOT deducted from good packets)
  - **Finished Goods after run: `50 + 188 = 238.0000 packet`**
- **Yield Variance:** `(188 - 200) / 200 × 100 = -6.00%` (`|-6.00%| > 3.00%` → **YIELD ALERT FLAGGED**)

### Step 4 & Step 5: Retailer A Order (150 Packets), Approval, GST Invoice & Dispatch
- Customer: **Retailer A** (Tamil Nadu `33` == Factory `33` → **Intra-State CGST + SGST**)
- Subtotal / Taxable Value: `150 × ₹50.00 = ₹7,500.00`
- GST @ 5%:
  - `CGST (2.5%) = 7,500.00 × 2.5 / 100 = ₹187.50`
  - `SGST (2.5%) = 7,500.00 × 2.5 / 100 = ₹187.50`
  - `IGST = ₹0.00`
  - **Grand Total = ₹7,875.00**
- Dispatch: Deducts `150` packets via `DISPATCH` ledger entry.
- **Finished Goods closing stock: `238 - 150 = 88.0000 packet`**

### Step 6: Distributor B Order (120 Packets, Karnataka) — Insufficient Stock & IGST
- Customer: **Distributor B** (Karnataka `29` != Factory `33` → **Inter-State IGST**)
- Available stock: `88 packet`; Requested: `120 packet`
- **Shortage Flagged:** `120 - 88 = 32 packet` (`stockSufficient = false`, `shortageQty = 32`)
- Strict approval (`allowShortage=false`) and dispatch (`POST /api/invoices/{id}/dispatch`) are **blocked with HTTP `409 Conflict`** returning `{available: 88, requested: 120, shortage: 32}`.
- If invoiced as backorder (`allowShortage=true` for tax preview):
  - Taxable Value: `120 × ₹50.00 = ₹6,000.00`
  - `IGST (5%) = ₹300.00`, `CGST = ₹0.00`, `SGST = ₹0.00`, **Total = ₹6,300.00** (dispatch remains strictly blocked).

### Step 7: Record ₹4,000.00 Payment from Retailer A
- Payment allocated to Retailer A's invoice (`₹7,875.00`): `₹4,000.00`
- **Retailer A Outstanding Balance:** `7,875.00 - 4,000.00 = ₹3,875.00` (Invoice status → `PARTIALLY_PAID`)
- Attempting to over-allocate (`₹5,000.00` > `₹3,875.00`) is rejected with HTTP `400 Bad Request`.

### Step 8: Add Production Expenses & Calculate Cost per Packet
- Expenses added to run: `LABOUR = ₹1,200.00`, `GAS_POWER = ₹600.00`
- **Cost Summary (`CostingRecord`):**
  - Raw Material Cost: `₹1,725.00 (Flour) + ₹1,470.00 (Oil) + ₹240.00 (Spice) = ₹3,435.00`
  - Packaging Cost: `₹485.00 (194 pouches) + ₹135.00 (9 cartons) = ₹620.00`
  - Labour Cost: `₹1,200.00`
  - Gas/Power Cost: `₹600.00`
  - **Total Run Cost:** `3,435.00 + 620.00 + 1,200.00 + 600.00 = ₹5,855.00`
  - **Cost per Good Packet:** `5,855.00 / 188 = ₹31.1436` (`₹31.14` rounded)
  - **Estimated Margin (vs ₹50.00 Ex-Tax Price):** `50.00 - 31.1436 = ₹18.8564/packet` (`37.71%`)

### Step 9: Monthly Reports & Exports
- All 16 reports (`SALES_REGISTER`, `GST_SUMMARY`, `PURCHASE_REGISTER`, `STOCK_LEDGER`, `COST_PER_PACKET`, `RECEIVABLES_AGEING`, etc.) query persisted transactions and export cleanly to CSV, Excel (`.xlsx`), and PDF.

---

## 3. Expected vs. Observed Benchmark Comparison Table

| Benchmark Check | PDF Expected Value | Observed Backend Test Value | Match |
| --- | --- | --- | :---: |
| Flour closing balance | `120 kg` | `120` kg | ✅ |
| Cooking oil closing balance | `19.5 L` | `19.5` L | ✅ |
| Salt & spice mix closing balance | `3.8 kg` | `3.8` kg | ✅ |
| Pouches closing balance | `306` pcs | `306` pcs | ✅ |
| Cartons closing balance | `21` pcs | `21` pcs | ✅ |
| Finished goods after run | `238` pkts | `238` pkts | ✅ |
| Finished goods after dispatch | `88` pkts | `88` pkts | ✅ |
| Yield variance | `-6%` (flagged) | `-6.0`% (`yieldAlert = true`) | ✅ |
| Oil consumption variance | `+5%` (flagged) | `5.00`% (`varianceFlagged = true`) | ✅ |
| Retailer A invoice | `₹7,500 + ₹187.50 CGST + ₹187.50 SGST = ₹7,875` | `7500.0 + 187.5 + 187.5 = 7875.0` | ✅ |
| Retailer A outstanding | `₹3,875` | `3875.0` | ✅ |
| Distributor B shortage & IGST | `32` pkts shortage; IGST applies | `shortageQty = 32`, `IGST = 300.0` (`6300.0` total), dispatch blocked (`409`) | ✅ |
| Cost per packet | Valuation + overhead rule stated | `₹31.1436` (`₹5,855.00 / 188`) | ✅ |
