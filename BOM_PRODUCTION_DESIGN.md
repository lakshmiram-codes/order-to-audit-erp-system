# BOM, Production & Variance Design

**Core Source:** [BomService.java](backend/src/main/java/com/factory/orderaudit/bom/BomService.java), [UnitConversionService.java](backend/src/main/java/com/factory/orderaudit/product/UnitConversionService.java), [ProductionService.java](backend/src/main/java/com/factory/orderaudit/production/ProductionService.java), [CostingService.java](backend/src/main/java/com/factory/orderaudit/costing/CostingService.java)

---

## 1. Versioned Bill of Materials (BOM)
Each finished `Product` can have multiple `BillOfMaterials` versions (`UNIQUE (product_id, version_number)`):
- Header fields: `product_id`, `version_number`, `batch_size`, `expected_output_qty`, `output_unit_code`, `effective_date`, `active`.
- Line items (`bom_items`): `inventory_item_id`, `item_role` (`RAW_MATERIAL` or `PACKAGING_MATERIAL`), `standard_qty`, `unit_code`, `packaging_rule` (`UNIT_PACK`, `OUTER_CARTON`, `BOM_PROPORTIONAL`).
- **Reproducibility & Multi-Pack Sharing:** Creating a new BOM auto-increments `version_number` and optionally deactivates the previous active version (`deactivatePrevious = true`). Existing `ProductionRun` records hold a foreign key `bom_id` to the exact historical version executed and an optional `pack_size_id` (`product_pack_sizes`), scaling expected output by `basePackWeightGrams / targetPackWeightGrams` (e.g., 200 packets of `200 g` = 80 packets of `500 g` sharing the same base recipe) while posting finished output to that pack size's isolated `FINISHED_GOOD` inventory item.

### Unit Conversion Service (`UnitConversionService`)
Units are defined in `units_of_measure` across three non-interchangeable categories:
- `WEIGHT`: `kg` (`1000 g`), `g` (`1 g`)
- `VOLUME`: `litre` (`1000 ml`), `ml` (`1 ml`)
- `COUNT`: `piece` (`1 piece`), `packet` (`1 packet`), `carton` (`20 packets`, or product-specific `packets_per_carton`)

`UnitConversionService.convert(...)` normalizes aliases (`l`/`ltr` → `litre`, `pcs` → `piece`, etc.) and throws `BusinessException` if categories or base units do not match (e.g., `kg` → `litre` is rejected).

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
