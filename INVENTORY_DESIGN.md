# Inventory & Stock Ledger Design

**Core Source:** [InventoryService.java](file:///c:/Users/Lenovo/Desktop/Projects/order-to-audit-system/backend/src/main/java/com/factory/orderaudit/inventory/InventoryService.java), [StockBalanceRepository.java](file:///c:/Users/Lenovo/Desktop/Projects/order-to-audit-system/backend/src/main/java/com/factory/orderaudit/inventory/StockBalanceRepository.java), [StockLedger.java](file:///c:/Users/Lenovo/Desktop/Projects/order-to-audit-system/backend/src/main/java/com/factory/orderaudit/inventory/StockLedger.java)

---

## 1. Inventory Separation Model
The system maintains strictly separated inventory categories via `InventoryItem.itemType` (`InventoryItemType`):
1. **`RAW_MATERIAL`** — e.g., Flour (`RM-FLOUR`, `kg`), Cooking oil (`RM-OIL`, `litre`), Salt and spice mix (`RM-SPICE`, `kg`).
2. **`PACKAGING_MATERIAL`** — e.g., 200 g pouch (`PKG-POUCH-200G`, `piece`), Carton (`PKG-CARTON`, `piece`).
3. **`WIP`** — supported in schema enum for optional intermediate tracking.
4. **`FINISHED_GOOD`** — 1-to-1 linked via `inventory_items.product_id` (`UNIQUE`), e.g., Murukku 200 g (`FG-MRK-200G`, `packet`). Creating a product in `ProductService` automatically provisions its `FINISHED_GOOD` inventory item and zeroed `StockBalance`.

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
  2. `newQty = oldQty - qtyInBase`; `newValue = (newQty == 0) ? 0.00 : newQty × avgUnitCost` (scale 2 `HALF_UP`).
  3. Returns `StockConsumptionResult(qtyInBase, unitCost, totalCost)` so `ProductionService` and `CostingService` record exact weighted average material costs.

---

## 4. Concurrency Control & Negative Stock Prevention
- **Database Row Locking:** `StockBalanceRepository.findWithLockByInventoryItemId` uses `@Lock(LockModeType.PESSIMISTIC_WRITE)`, emitting PostgreSQL `SELECT ... FOR UPDATE`.
- **Verification:** `ConcurrencyAndIntegrityIntegrationTest` spawns two concurrent threads competing to consume 35 packets each from a 50-packet balance; the row lock guarantees exactly 1 succeeds (leaving 15 packets) and the second throws `InsufficientStockException` (HTTP `409 Conflict` with `{itemName, available, requested, shortage}`), preventing negative balances and lost updates.
- **Audited Adjustments & Low-Stock Alerts:** Manual stock corrections require creating a `StockAdjustment` document with a mandatory reason, logged to `audit_logs`. `StockBalanceRepository.findLowStockItems()` flags any active item where `quantityOnHand <= reorderLevel`.
