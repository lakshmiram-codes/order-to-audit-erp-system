# Inventory & Stock Ledger Design

**Core Source:** [InventoryService.java](backend/src/main/java/com/factory/orderaudit/inventory/InventoryService.java), [StockBalanceRepository.java](backend/src/main/java/com/factory/orderaudit/inventory/StockBalanceRepository.java), [StockLedger.java](backend/src/main/java/com/factory/orderaudit/inventory/StockLedger.java)

---

## 1. Inventory Separation Model
The system maintains strictly separated inventory categories via `InventoryItem.itemType` (`InventoryItemType`):
1. **`RAW_MATERIAL`** — e.g., Flour (`RM-FLOUR`, `kg`), Cooking oil (`RM-OIL`, `litre`), Salt and spice mix (`RM-SPICE`, `kg`).
2. **`PACKAGING_MATERIAL`** — e.g., 200 g pouch (`PKG-POUCH-200G`, `piece`), Carton (`PKG-CARTON`, `piece`).
3. **`WIP`** — supported in schema enum for optional intermediate tracking.
4. **`FINISHED_GOOD`** — linked per product pack size via `inventory_items.pack_size_id` (`UNIQUE`), e.g., Murukku 200 g (`FG-MRK-200G`, `packet`). Creating a product or adding a pack size via `ProductService` automatically provisions an isolated `FINISHED_GOOD` inventory item and zeroed `StockBalance`.

---

## 2. Ledger-First Balance Equation & Immutability
No API endpoint allows directly overwriting `stock_balances.quantity_on_hand`. Every stock change goes through `InventoryService.recordReceipt(...)` or `InventoryService.consumeStock(...)` inside a `@Transactional` boundary and appends an immutable `StockLedger` record:

$$\text{Closing Stock} = \text{Opening Stock} + \text{Receipts} - \text{Issues} - \text{Dispatches} \pm \text{Adjustments}$$

### Stock Transaction Types & Source Document Linkage
| `StockTransactionType` | Sign | `source_doc_type` | Triggering Service Method |
| --- | :---: | --- | --- |
| `OPENING` | `+` | `OPENING_SEED` | `BenchmarkDataSeeder.run` |
| `PURCHASE_RECEIPT` | `+` | `PURCHASE` | `PurchaseService.receivePurchase` |
| `PRODUCTION_OUTPUT` | `+` | `PRODUCTION_RUN` | `ProductionService.recordOutputAndPost` |
| `PRODUCTION_ISSUE` | `−` | `PRODUCTION_RUN` | `ProductionService.issueMaterials` |
| `PACKAGING_CONSUMPTION` | `−` | `PRODUCTION_RUN` | `ProductionService.recordOutputAndPost` |
| `PACKAGING_WASTAGE` | `−` | `PRODUCTION_RUN` | `ProductionService.recordOutputAndPost` |
| `DISPATCH` | `−` | `INVOICE_DISPATCH` | `InvoiceService.dispatchInvoice` |
| `ADJUSTMENT_IN` / `ADJUSTMENT_OUT` | `+` / `−` | `STOCK_ADJUSTMENT` | `InventoryService.recordAdjustment` |

Every `StockLedger` row records: `inventory_item_id`, `transaction_type`, `quantity_delta`, `balance_after`, `unit_code`, `unit_cost`, `total_cost`, `source_doc_type`, `source_doc_id`, `source_doc_number`, `transaction_date`, `created_by`, and `remarks`.

---

## 3. Receipt & Consumption Workflows

```mermaid
flowchart LR
    A[Purchase / Production Output / Adj+] --> B[Acquire PESSIMISTIC_WRITE Lock on StockBalance]
    B --> C[Convert Qty to Item Base Unit via UnitConversionService]
    C --> D[Recompute Weighted Avg Cost & Total Value]
    D --> E[Update StockBalance & Append StockLedger +]

    F[Material Issue / Dispatch / Adj-] --> G[Acquire PESSIMISTIC_WRITE Lock on StockBalance]
    G --> H[Convert Qty to Item Base Unit]
    H --> I{quantityOnHand >= qtyInBase?}
    I -- No --> J[Throw InsufficientStockException -> HTTP 409]
    I -- Yes --> K[Deduct Qty at Current avgUnitCost & Append StockLedger -]
```

### Weighted Average Valuation Arithmetic (`BigDecimal`)
- **On Receipt (`recordReceipt`):**
  1. `qtyInBase = unitConversionService.convert(quantity, unitCode, item.unitCode)` (scale 4, `HALF_UP`)
  2. `totalIncomingCost = (quantity × unitCostInGivenUnit)` (scale 2, `HALF_UP`)
  3. `newQty = oldQty + qtyInBase` (scale 4)
  4. `newValue = oldValue + totalIncomingCost` (scale 2)
  5. `newAvgCost = newValue / newQty` (scale 4, `HALF_UP`)
- **On Consumption (`consumeStock`):**
  1. Consumes at current `avgUnitCost` (`totalCost = qtyInBase × avgUnitCost`, scale 2 `HALF_UP`).
  2. `newQty = oldQty - qtyInBase`; `newValue = (newQty == 0) ? 0.00 : oldValue - totalCost` (preventing rounding drift against ledger sums), and `newAvgCost = newValue / newQty` (scale 4 `HALF_UP`).
  3. Returns `StockConsumptionResult(qtyInBase, unitCost, totalCost)` so `ProductionService` and `CostingService` record exact weighted average material costs.

- **On Adjustment (`recordAdjustment`):**
  - `INCREASE` adjustments convert `request.quantity()` from `request.unitCode()` to the item's base unit (`kg`/`litre`) before applying `avgUnitCost`, ensuring `g`/`ml` adjustments value accurately.

---

## 4. Concurrency, Immutability & Reconciliation
- **Database Row Locking:** `StockBalanceRepository.findWithLockByInventoryItemId` uses `@Lock(LockModeType.PESSIMISTIC_WRITE)`, emitting PostgreSQL `SELECT ... FOR UPDATE`.
- **Database-Level Immutability:** `StockLedger` is annotated `@Immutable` and guarded by PostgreSQL trigger `trg_stock_ledger_immutable` (`BEFORE UPDATE OR DELETE`), rejecting any mutation or deletion of posted ledger rows.
- **Reconciliation (`GET /api/inventory/reconciliation`, `POST /api/inventory/reconcile/{itemId}`):** Compares `stock_balances` (`quantity_on_hand`, `total_value`) against `SUM(stock_ledger)` without silently overwriting balances; discrepancies are resolved only through explicit audited adjustment/reconciliation records.
- **Verification:** `ConcurrencyAndIntegrityIntegrationTest` and `InventoryCorrectnessIntegrationTest` verify row locking, `oldValue - totalCost` consistency, `kg/g` and `litre/ml` adjustments, DB-level ledger immutability, and reconciliation.
