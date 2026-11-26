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

## 2. Phase 7 Production Run State Machine & Workflow

```mermaid
stateDiagram-v2
    [*] --> DRAFT: Create Run (BOM Snapshot)
    [*] --> PLANNED: Create Planned Run (BOM Snapshot)
    DRAFT --> IN_PROGRESS: Start & Issue Materials (Lock + Stock Check)
    PLANNED --> IN_PROGRESS: Start & Issue Materials (Lock + Stock Check)
    IN_PROGRESS --> COMPLETED: Record Actuals & Output -> Complete (Atomic Settlement)
    DRAFT --> CANCELLED: Cancel
    PLANNED --> CANCELLED: Cancel
    IN_PROGRESS --> CANCELLED: Cancel (Reverse Issued Stock)
```

*(Legacy endpoints `/api/production-runs/**` transitioning `CREATED → MATERIALS_ISSUED → POSTED` remain preserved for existing workflows alongside `/api/production/**`.)*

1. **Create Run (`POST /api/production`):** Selects active `FINISHED_GOOD` product, optional `packSize`, active BOM version, planned output quantity (or batch size), date, and supervisor. Captures an immutable snapshot (`bom_version_number`, `expected_output_unit_code`, `material_name_snapshot`, `planned_qty`, `planned_base_qty`) on `production_runs` & `material_issues` so subsequent BOM changes never alter historical runs.
2. **Inventory Availability Check (`GET /api/production/{id}/availability`):** Compares normalized required base quantities against `stock_balances` per inventory item (pack-size isolated) and reports exact shortages before production start.
3. **Start & Material Issue (`POST /api/production/{id}/start`):** Locks `ProductionRun` (`PESSIMISTIC_WRITE`), sorts materials by `inventoryItemId` ascending to lock `StockBalance` deterministically without deadlocks, re-verifies sufficient stock, deducts planned quantities transactionally via `InventoryService.consumeStock` (`PRODUCTION_ISSUE` / `PACKAGING_CONSUMPTION`), prevents duplicate starts, and rolls back completely if any single material is short.
4. **Record Actual Consumption (`PUT /api/production/{id}/materials/actual`):** Differentiates planned, issued, actual consumed, damaged/wasted, and returned unused quantities per material; rejects negative values, `returnedQty > issuedQty`, unreconciled discrepancies, and post-completion edits. Preserves damaged packaging breakdown without double-decrementing stock.
5. **Record Output (`PUT /api/production/{id}/output`):** Records `goodOutputQty` and `rejectedOutputQty` separately in product/pack units; rejected output is tracked for yield analysis and **never** added to sellable finished-goods stock.
6. **Complete Production (`POST /api/production/{id}/complete`):** Atomically settles extra material consumption (`PRODUCTION_ISSUE` / `PACKAGING_CONSUMPTION`), returns unused issued stock (`PRODUCTION_RETURN`), receives good output into target pack-size `FINISHED_GOOD` stock (`PRODUCTION_OUTPUT`, preserving weighted-average material valuation snapshots without Phase 10 costing/overhead calculations), computes final variance (`ProductionVarianceService`), prevents duplicate completion, and emits audit events (`PRODUCTION_CREATED`, `PRODUCTION_UPDATED`, `PRODUCTION_STARTED`, `PRODUCTION_MATERIAL_ISSUED`, `PRODUCTION_ACTUALS_RECORDED`, `PRODUCTION_OUTPUT_RECORDED`, `PRODUCTION_COMPLETED`, `PRODUCTION_CANCELLED`).

---

## 3. Production Variance Calculations & Tolerance Rules (`ProductionVarianceService`)
Configurable tolerance (`app.factory.variance-tolerance-pct`, default **`3.00%`**; never hardcoded across services):

### Output Yield Variance
$$\text{Yield Variance \%} = \frac{\text{Actual Good Output} - \text{Expected Output}}{\text{Expected Output}} \times 100$$
- Example benchmark: `(188 - 200) / 200 × 100 = -6.00%` (`shortfall = 12`, `ABOVE_TOLERANCE`).

### Material Consumption Variance
$$\text{Material Variance \%} = \frac{\text{Actual Consumption} - \text{Planned Consumption}}{\text{Planned Consumption}} \times 100$$
- Example benchmark: Flour `0%` (`WITHIN_TOLERANCE`), Oil `+5.00%` (`ABOVE_TOLERANCE`), Spice `0%` (`WITHIN_TOLERANCE`), Pouches `194 vs 200` = `-3.00%` (`WITHIN_TOLERANCE`), Cartons `9 vs 10` = `-10.00%` (`ABOVE_TOLERANCE`).
- Statuses: `WITHIN_TOLERANCE` (`|var%| <= tolerance`), `ABOVE_TOLERANCE` (`|var%| > tolerance`), `NOT_APPLICABLE`.

---

## 4. Costing & Overhead Allocation (`CostingService`)
For every posted production run:
$$\text{Total Production Cost} = \text{Raw Material Cost} + \text{Packaging Cost (incl. wastage)} + \text{Labour} + \text{Gas/Power} + \text{Other Overheads}$$
$$\text{Cost per Good Packet} = \frac{\text{Total Production Cost}}{\text{Actual Good Output}}$$
$$\text{Estimated Margin per Packet} = \text{Base Selling Price (Ex-Tax)} - \text{Cost per Good Packet}$$
- Raw materials and packaging use **Weighted Average Valuation**.
- **Overhead Allocation Rule:** 100% of direct run expenses (`LABOUR`, `GAS_POWER`, `OTHER`) and packaging wastage are absorbed by the actual good packets produced, ensuring yield loss and wastage reflect directly in unit cost.
