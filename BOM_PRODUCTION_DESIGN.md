# BOM, Production & Variance Design

**Core Source:** [BomService.java](backend/src/main/java/com/factory/orderaudit/bom/BomService.java), [BomCalculationService.java](backend/src/main/java/com/factory/orderaudit/bom/BomCalculationService.java), [BomController.java](backend/src/main/java/com/factory/orderaudit/bom/BomController.java), [UnitConversionService.java](backend/src/main/java/com/factory/orderaudit/product/UnitConversionService.java), [ProductionService.java](backend/src/main/java/com/factory/orderaudit/production/ProductionService.java), [CostingService.java](backend/src/main/java/com/factory/orderaudit/costing/CostingService.java)

---

## 1. Versioned Bill of Materials (BOM) — Phase 6 Design

### 1.1 BOM Structure & Component Classification (`V1` + `V3` + `V8`)
Each finished product (`product_type = FINISHED_GOOD`, optional `pack_size_id`) can maintain versioned Bills of Materials (`UNIQUE (bom_code, version_number)` and `UNIQUE (product_id, COALESCE(pack_size_id, 0), version_number)`):
- **Header (`bill_of_materials`):** `bom_code`, `product_id`, optional `pack_size_id` (`product_pack_sizes`), `version_number`, `batch_size`, `expected_output_qty`, `output_unit_code`, `status` (`DRAFT`, `ACTIVE`, `INACTIVE`, `SUPERSEDED`), `effective_date`, `effective_until`, `active` (synchronized with `status == ACTIVE`), `description`, `notes`, `created_by`, `created_at`, `updated_by`, `updated_at`.
- **Components (`bom_items`):** `inventory_item_id`, `item_role` (`RAW_MATERIAL` or `PACKAGING_MATERIAL`; `FINISHED_GOOD` / `WIP` disallowed as BOM inputs), `standard_qty`, `unit_code`, `base_qty` (normalized via `UnitConversionService`), `packaging_rule` (`UNIT_PACK`, `OUTER_CARTON`, `BOM_PROPORTIONAL`), `remarks`, `created_at`. Duplicate components within the same BOM version are rejected (`UNIQUE (bom_id, inventory_item_id)`).

### 1.2 Version Management & Activation Rules (`BomService`)
1. **Immutable Active Versions:** Once a BOM is `ACTIVE` (or `SUPERSEDED`/`INACTIVE`), its components cannot be edited directly (`PUT /api/boms/{id}` accepts `DRAFT` only).
2. **Cloning to Draft (`POST /api/boms/{id}/create-version`):** Copies header metadata and all components into a new `DRAFT` version with incremented `version_number`, leaving historical versions completely intact.
3. **Activation Validation & Concurrency Safety (`POST /api/boms/{id}/activate`):**
   - Rejects incomplete BOMs (`0` components), inactive products, non-`FINISHED_GOOD` products, inactive pack sizes, or inactive components.
   - Acquires a pessimistic row lock on `Product` (`ProductRepository.findWithLockById`) and enforces PostgreSQL partial unique index `uq_bom_single_active_per_product_pack` (`WHERE status = 'ACTIVE'`) so concurrent activation requests can never produce multiple active BOMs for the same `(product_id, pack_size_id)`.
   - Automatically transitions any prior `ACTIVE` version for that `(product_id, pack_size_id)` to `SUPERSEDED`.
4. **Comparison (`GET /api/boms/{fromId}/compare/{toId}`):** Computes side-by-side `ADDED`, `REMOVED`, `MODIFIED`, and `UNCHANGED` component differences across versions of the same product and pack size.
5. **Audit Events (`AuditService`):** Emits `BOM_CREATED`, `BOM_DRAFT_UPDATED`, `BOM_VERSION_CREATED`, `BOM_ACTIVATED`, and `BOM_DEACTIVATED`.

### 1.3 Read-Only BOM Scaling Calculator (`BomCalculationService`)
- Formula (strict `BigDecimal` arithmetic, zero `double`/`float`):
  $$\text{Required Qty} = \text{BOM Component Qty} \times \frac{\text{Requested Output}}{\text{BOM Expected Output}}$$
- Endpoint (`POST /api/boms/{id}/calculate`, read-only transaction): returns scaled required quantities and converted `baseUnitCode` quantities (e.g., Murukku `200 g` benchmark BOM `200 packets` scaled to `400 packets` = `80 kg` Flour, `20 litre` Oil, `2.4 kg` Spice, `400 piece` Pouches, `20 piece` Cartons).
- **Strict Isolation:** BOM operations and calculations are planning/specification operations only and never modify `stock_balances` or append `stock_ledger` entries.

### 1.4 Unit Conversion Service (`UnitConversionService`)
Units are defined in `units_of_measure` across three non-interchangeable categories:
- `WEIGHT`: `kg` (`1000 g`), `g` (`1 g`)
- `VOLUME`: `litre` (`1000 ml`), `ml` (`1 ml`)
- `COUNT`: `piece` (`1 piece`), `packet` (`1 packet`), `carton` (`product/pack-specific packets_per_carton`, defaulting only when explicit count metadata applies)

`UnitConversionService` normalizes aliases (`l`/`ltr` → `litre`, `pcs` → `piece`, etc.), validates units via `requireValidUnit(...)`, passes product/pack-specific `packetsPerCarton`, and throws `BusinessException` on cross-category conversions (e.g., `kg` → `litre` or `piece` → `packet`).

### 1.5 BOM Role Permissions
- **Read & Read-Only Calculator (`GET /api/boms/**`, `POST /api/boms/{id}/calculate`):** `ADMIN`, `PRODUCTION_SUPERVISOR`, `OWNER`, `ACCOUNTANT_AUDITOR` (`SALESMAN` denied with `403`).
- **Create / Edit Draft / Create Version / Activate / Deactivate:** `ADMIN` and `PRODUCTION_SUPERVISOR` only (`OWNER`, `ACCOUNTANT_AUDITOR`, `SALESMAN` denied with `403`).

*(Note: Phase 6 delivers BOM definition, versioning, comparison, and read-only requirement calculation only; Phase 7 production workflow enhancements remain separate.)*

---

## 2. Production Run State Machine & Workflow

```mermaid
stateDiagram-v2
    [*] --> CREATED: Create Production Run (scale BOM by batchSize)
    CREATED --> MATERIALS_ISSUED: Issue Raw Materials (deduct RAW_MATERIAL stock)
    MATERIALS_ISSUED --> POSTED: Record Output & Packaging (deduct PACKAGING, add FINISHED_GOOD)
```

1. **Create Run (`createRun`):** Scales BOM expected output and each BOM item's `planned_qty` proportionally:
   $$\text{Planned Qty} = \frac{\text{Standard Qty} \times \text{Run Batch Size}}{\text{BOM Batch Size}}$$
   Displays live `availableStock` from `stock_balances` alongside each planned material.
2. **Issue Raw Materials (`issueMaterials`):** Floor supervisor enters actual issued quantities. `ProductionService` converts units, deducts raw materials via `InventoryService.consumeStock` (`PRODUCTION_ISSUE`), captures `unit_cost` & `total_cost`, and prevents duplicate confirmation per line (`mi.isConfirmed()`).
3. **Record Output & Post (`recordOutputAndPost`):**
   - Guards against unissued raw materials and duplicate posting (`status == POSTED`).
   - **BOM-Driven Packaging Consumption (zero hard-coded item names):** Evaluates each packaging item in `bom_items` via explicit `packagingUsages` overrides or `BomItem.packagingRule` (`UNIT_PACK`, `OUTER_CARTON`, `BOM_PROPORTIONAL`) and `standardQty / expectedOutputQty` ratios.
   - Deducts consumed packaging (`PACKAGING_CONSUMPTION`) and damaged packaging (`PACKAGING_WASTAGE`) separately without double-deducting damaged packaging from `goodOutputQty`.
   - Adds `actualGoodOutput` to the target pack size's `FINISHED_GOOD` stock (`PRODUCTION_OUTPUT`), saves a `ProductionOutput` snapshot, triggers `CostingService.calculateOrUpdateForRun`, and logs `AuditService`.
4. **Add Expenses (`addExpense`):** Records `LABOUR`, `GAS_POWER`, and `OTHER` expenses and recalculates `CostingRecord` immediately if the run is already `POSTED`.

---

## 3. Variance Calculations & Tolerance Rules
Configurable tolerance (`app.factory.variance-tolerance-pct`, default **`3.00%`**):

### Consumption Variance
$$\text{Variance Qty} = \text{Issued Qty} - \text{Planned Qty}$$
$$\text{Consumption Variance \%} = \frac{\text{Issued Qty} - \text{Planned Qty}}{\text{Planned Qty}} \times 100$$
- **Raw Materials (`RAW_MATERIAL`):** Flagged (`variance_flagged = true`) whenever $|\text{Variance \%}| > 3.00\%$ (catches both over-consumption and under-issue).
- **Packaging Materials (`PACKAGING_MATERIAL`):** Flagged when $\text{Variance \%} > 3.00\%$ (excess packaging wastage). Under-use of cartons/pouches caused by lower good output (e.g., 9 cartons used for 188 packets instead of 10 for 200 packets) is already captured by Yield Variance rather than triggering a false consumption alert.

### Yield Variance
$$\text{Yield Variance \%} = \frac{\text{Actual Good Output} - \text{Expected Output}}{\text{Expected Output}} \times 100$$
- Flagged (`yield_alert = true`) whenever $|\text{Yield Variance \%}| > 3.00\%$.

---

## 4. Costing & Overhead Allocation (`CostingService`)
For every posted production run:
$$\text{Total Production Cost} = \text{Raw Material Cost} + \text{Packaging Cost (incl. wastage)} + \text{Labour} + \text{Gas/Power} + \text{Other Overheads}$$
$$\text{Cost per Good Packet} = \frac{\text{Total Production Cost}}{\text{Actual Good Output}}$$
$$\text{Estimated Margin per Packet} = \text{Base Selling Price (Ex-Tax)} - \text{Cost per Good Packet}$$
- Raw materials and packaging use **Weighted Average Valuation**.
- **Overhead Allocation Rule:** 100% of direct run expenses (`LABOUR`, `GAS_POWER`, `OTHER`) and packaging wastage are absorbed by the actual good packets produced, ensuring yield loss and wastage reflect directly in unit cost.
