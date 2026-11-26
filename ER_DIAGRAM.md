# Entity-Relationship Diagram & Schema Reference

**Database Engine:** PostgreSQL 15+ (Flyway migrations [V1__init_schema.sql](backend/src/main/resources/db/migration/V1__init_schema.sql) through [V9__phase7_production_management.sql](backend/src/main/resources/db/migration/V9__phase7_production_management.sql))

---

## 1. Visual ER Diagram (34 Core Tables from V1 + `invoice_sequences` in V3 = 35 Tables)

```mermaid
erDiagram
    users ||--o{ user_roles : has
    roles ||--o{ user_roles : grants
    users ||--o{ customers : assigned_salesman
    users ||--o{ sales_orders : salesman_creates
    users ||--o{ production_runs : supervisor

    customers ||--o{ customer_addresses : has
    customers ||--o{ customer_prices : custom_pricing
    customers ||--o{ sales_orders : places
    customers ||--o{ invoices : billed_to
    customers ||--o{ payments : pays

    suppliers ||--o{ purchases : supplies
    purchases ||--|{ purchase_items : contains
    inventory_items ||--o{ purchase_items : receives

    units_of_measure ||--o{ products : base_unit
    units_of_measure ||--o{ inventory_items : base_unit
    products ||--o{ product_pack_sizes : pack_variants
    products ||--o{ product_prices : list_prices
    products ||--o{ customer_prices : overrides
    products ||--o| inventory_items : finished_good_link
    products ||--o{ bill_of_materials : recipe_versions

    inventory_items ||--|| stock_balances : maintains
    inventory_items ||--o{ stock_ledger : appends
    inventory_items ||--o{ stock_adjustments : adjusts

    bill_of_materials ||--|{ bom_items : defines
    inventory_items ||--o{ bom_items : ingredient_or_pkg
    bill_of_materials ||--o{ production_runs : executes
    production_runs ||--|{ material_issues : consumes
    production_runs ||--o{ production_outputs : records
    production_runs ||--o{ production_expenses : incurs
    production_runs ||--o| costing_records : costs
    costing_records ||--o{ overhead_allocations : allocates

    sales_orders ||--|{ sales_order_items : contains
    sales_orders ||--o| invoices : generates
    invoices ||--|{ invoice_items : lines
    invoices ||--o{ credit_notes : reverses
    invoices ||--o| dispatches : ships
    sales_orders ||--o| dispatches : fulfills

    payments ||--o{ payment_allocations : allocates
    invoices ||--o{ payment_allocations : settles
```

---

## 2. Entities, Keys & Database Constraints

### 2.1 Authentication & Reference
| Table | JPA Entity | Primary Key | Foreign Keys | Unique & Check Constraints |
| --- | --- | --- | --- | --- |
| `roles` | `Role` | `id BIGSERIAL` | — | `UNIQUE (name)` (`SALESMAN`, `ADMIN`, `PRODUCTION_SUPERVISOR`, `ACCOUNTANT_AUDITOR`, `OWNER`) |
| `users` | `User` | `id BIGSERIAL` | — | `UNIQUE (username)`, `UNIQUE (email)` |
| `user_roles` | Join table on `User.roles` | `PK (user_id, role_id)` | `user_id → users(id) ON DELETE CASCADE`, `role_id → roles(id) ON DELETE CASCADE` | Composite PK prevents duplicate role assignment |
| `units_of_measure` | `UnitOfMeasure` | `code VARCHAR(20)` | — | Stores `category` (`WEIGHT`, `VOLUME`, `COUNT`), `base_unit_code`, `conversion_to_base NUMERIC(18,6)` |

### 2.2 Customers, Suppliers & Products
| Table | JPA Entity | Primary Key | Foreign Keys | Unique & Integrity Constraints |
| --- | --- | --- | --- | --- |
| `customers` | `Customer` | `id BIGSERIAL` | `assigned_salesman_id → users(id)` | `UNIQUE (code)`; `credit_limit NUMERIC(14,2) DEFAULT 0` |
| `customer_addresses` | `CustomerAddress` | `id BIGSERIAL` | `customer_id → customers(id) ON DELETE CASCADE` | `address_type` (`BILLING`/`SHIPPING`) |
| `suppliers` | `Supplier` | `id BIGSERIAL` | — | `UNIQUE (code)` |
| `products` | `Product` | `id BIGSERIAL` | `unit_code → units_of_measure(code)` | `UNIQUE (sku)`; `gst_rate NUMERIC(5,2)`, `base_selling_price NUMERIC(14,2)` |
| `product_pack_sizes` | `ProductPackSize` | `id BIGSERIAL` | `product_id → products(id) ON DELETE CASCADE` | `UNIQUE (product_id, pack_label)` |
| `product_prices` | `ProductPrice` | `id BIGSERIAL` | `product_id → products(id) ON DELETE CASCADE` | Date-ranged `effective_from`, `effective_to` |
| `customer_prices` | `CustomerPrice` | `id BIGSERIAL` | `customer_id → customers(id) ON DELETE CASCADE`, `product_id → products(id) ON DELETE CASCADE` | `UNIQUE (customer_id, product_id, effective_from)` |

### 2.3 Inventory & Purchases
| Table | JPA Entity | Primary Key | Foreign Keys | Unique, Indexes & Concurrency Constraints |
| --- | --- | --- | --- | --- |
| `inventory_items` | `InventoryItem` | `id BIGSERIAL` | `unit_code → units_of_measure(code)`, `product_id → products(id)`, `pack_size_id → product_pack_sizes(id)` | `UNIQUE (code)`, `UNIQUE (pack_size_id)` (per-pack-size finished goods isolation) |
| `stock_balances` | `StockBalance` | `inventory_item_id BIGINT` (`@MapsId`) | `inventory_item_id → inventory_items(id) ON DELETE CASCADE` | Optimistic `@Version BIGINT` + Pessimistic `SELECT ... FOR UPDATE` (`PESSIMISTIC_WRITE`) |
| `stock_ledger` | `StockLedger` | `id BIGSERIAL` | `inventory_item_id → inventory_items(id)`, `unit_code → units_of_measure(code)`, `created_by → users(id)` | Append-only (`@Immutable` + DB trigger `trg_stock_ledger_immutable`); `idx_stock_ledger_item_date`, `idx_stock_ledger_source` |
| `stock_adjustments` | `StockAdjustment` | `id BIGSERIAL` | `inventory_item_id → inventory_items(id)`, `unit_code → units_of_measure(code)`, `created_by → users(id)` | `UNIQUE (adjustment_number)` |
| `purchases` | `Purchase` | `id BIGSERIAL` | `supplier_id → suppliers(id)`, `received_by → users(id)`, `created_by → users(id)` | `UNIQUE (purchase_number)` |
| `purchase_items` | `PurchaseItem` | `id BIGSERIAL` | `purchase_id → purchases(id) ON DELETE CASCADE`, `inventory_item_id → inventory_items(id)`, `unit_code → units_of_measure(code)` | Optional `batch_number`, `expiry_date` |

### 2.4 BOM, Production & Costing
| Table | JPA Entity | Primary Key | Foreign Keys | Unique & Integrity Constraints |
| --- | --- | --- | --- | --- |
| `bill_of_materials` | `BillOfMaterials` | `id BIGSERIAL` | `product_id → products(id)`, `pack_size_id → product_pack_sizes(id)`, `output_unit_code → units_of_measure(code)`, `created_by/updated_by → users(id)` | `UNIQUE (bom_code, version_number)`, `uq_bom_product_pack_version`, partial unique `uq_bom_single_active_per_product_pack` (`WHERE status = 'ACTIVE'`); `status` (`DRAFT`, `ACTIVE`, `INACTIVE`, `SUPERSEDED`) |
| `bom_items` | `BomItem` | `id BIGSERIAL` | `bom_id → bill_of_materials(id) ON DELETE CASCADE`, `inventory_item_id → inventory_items(id)`, `unit_code → units_of_measure(code)` | `UNIQUE (bom_id, inventory_item_id)`; `item_role` (`RAW_MATERIAL`/`PACKAGING_MATERIAL`), `base_qty`, `packaging_rule` (`UNIT_PACK`, `OUTER_CARTON`, `BOM_PROPORTIONAL`), `remarks`, `created_at` |
| `production_runs` | `ProductionRun` | `id BIGSERIAL` | `product_id → products(id)`, `bom_id → bill_of_materials(id)`, `pack_size_id → product_pack_sizes(id)`, `supervisor_id/posted_by/updated_by → users(id)` | `UNIQUE (run_number)`; `status` (`DRAFT`, `PLANNED`, `IN_PROGRESS`, `COMPLETED`, `CANCELLED` + legacy `CREATED`, `MATERIALS_ISSUED`, `POSTED`); `bom_version_number`, `expected_output_unit_code`, timestamps (`planned_start_at`, `started_at`, `completed_at`, `updated_at`), `actuals_recorded` |
| `material_issues` | `MaterialIssue` | `id BIGSERIAL` | `production_run_id → production_runs(id) ON DELETE CASCADE`, `inventory_item_id → inventory_items(id)`, `bom_item_id → bom_items(id)`, `unit_code → units_of_measure(code)` | `UNIQUE (production_run_id, inventory_item_id)`; BOM snapshot (`material_name_snapshot`, `planned_qty`, `planned_base_qty`), `issued_qty`, `actual_consumed_qty`, `wastage_qty`, `returned_qty`, `actual_base_qty`, `unit_cost`, `total_cost`, `remarks` |
| `production_outputs` | `ProductionOutput` | `id BIGSERIAL` | `production_run_id → production_runs(id) ON DELETE CASCADE`, `product_id → products(id)`, `pack_size_id → product_pack_sizes(id)`, `unit_code → units_of_measure(code)`, `recorded_by → users(id)` | Separates `good_output_qty` from `damaged_output_qty` (rejected output never added to sellable inventory) alongside `raw_wastage_qty`, `damaged_pouches_qty`, `cartons_used_qty` |
| `production_expenses` | `ProductionExpense` | `id BIGSERIAL` | `production_run_id → production_runs(id) ON DELETE CASCADE`, `recorded_by → users(id)` | `expense_type` (`LABOUR`, `GAS_POWER`, `OTHER`) |
| `costing_records` | `CostingRecord` | `id BIGSERIAL` | `production_run_id → production_runs(id)` | `UNIQUE (production_run_id)` |
| `overhead_allocations` | `OverheadAllocation` | `id BIGSERIAL` | `costing_record_id → costing_records(id) ON DELETE CASCADE` | Per-category breakdown (`LABOUR`, `GAS_POWER`, `OTHER`) |

### 2.5 Sales, GST Invoicing, Dispatch, Payments & Audit
| Table | JPA Entity | Primary Key | Foreign Keys | Unique, Indexes & Integrity Constraints |
| --- | --- | --- | --- | --- |
| `sales_orders` | `SalesOrder` | `id BIGSERIAL` | `customer_id → customers(id)`, `salesman_id → users(id)`, `approved_by → users(id)` | `UNIQUE (order_number)`, `UNIQUE (idempotency_key)`; `idx_sales_orders_salesman`, `idx_sales_orders_customer` |
| `sales_order_items` | `SalesOrderItem` | `id BIGSERIAL` | `sales_order_id → sales_orders(id) ON DELETE CASCADE`, `product_id → products(id)`, `pack_size_id → product_pack_sizes(id)`, `unit_code → units_of_measure(code)` | Stores `pack_label`, `unit_price NUMERIC(14,2)`, `line_subtotal NUMERIC(14,2)` |
| `invoices` | `Invoice` | `id BIGSERIAL` | `sales_order_id → sales_orders(id)`, `customer_id → customers(id)`, `created_by → users(id)` | `UNIQUE (invoice_number)`, `UNIQUE (sales_order_id)`; `idx_invoices_customer_date` |
| `invoice_sequences` | Native SQL UPSERT (`InvoiceSequenceService`) | `financial_year VARCHAR(15)` | — | Atomic FY invoice sequence counter (`ON CONFLICT DO UPDATE ... RETURNING`) |
| `invoice_items` | `InvoiceItem` | `id BIGSERIAL` | `invoice_id → invoices(id) ON DELETE CASCADE`, `product_id → products(id)`, `pack_size_id → product_pack_sizes(id)`, `unit_code → units_of_measure(code)` | Line-level `cgst_amount`, `sgst_amount`, `igst_amount`, `line_total` |
| `credit_notes` | `CreditNote` | `id BIGSERIAL` | `invoice_id → invoices(id)`, `created_by → users(id)` | `UNIQUE (credit_note_number)`; posted invoices reversed only via credit notes |
| `dispatches` | `Dispatch` | `id BIGSERIAL` | `sales_order_id → sales_orders(id)`, `invoice_id → invoices(id)`, `dispatched_by → users(id)` | `UNIQUE (dispatch_number)`, `UNIQUE (sales_order_id)`, `UNIQUE (invoice_id)` (idempotent dispatch) |
| `payments` | `Payment` | `id BIGSERIAL` | `customer_id → customers(id)`, `recorded_by → users(id)` | `UNIQUE (payment_number)` |
| `payment_allocations` | `PaymentAllocation` | `id BIGSERIAL` | `payment_id → payments(id) ON DELETE CASCADE`, `invoice_id → invoices(id)` | `UNIQUE (payment_id, invoice_id)` |
| `audit_logs` | `AuditLog` | `id BIGSERIAL` | — | `idx_audit_logs_entity (entity_type, entity_id)`, `idx_audit_logs_created (created_at DESC)` |
