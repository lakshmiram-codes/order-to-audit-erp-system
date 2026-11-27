-- ============================================================================
-- V10: Phase 8 - Sales Orders Lifecycle, Immutable Invoice Snapshots & Partial Dispatch
-- ============================================================================

-- 1. Sales orders lifecycle & delivery metadata
ALTER TABLE sales_orders
    ADD COLUMN IF NOT EXISTS requested_delivery_date DATE,
    ADD COLUMN IF NOT EXISTS submitted_by BIGINT REFERENCES users(id),
    ADD COLUMN IF NOT EXISTS submitted_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS rejected_by BIGINT REFERENCES users(id),
    ADD COLUMN IF NOT EXISTS rejected_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS cancelled_by BIGINT REFERENCES users(id),
    ADD COLUMN IF NOT EXISTS cancelled_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS cancellation_reason VARCHAR(500),
    ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;

UPDATE sales_orders
SET submitted_by = salesman_id,
    submitted_at = created_at
WHERE status IN ('SUBMITTED', 'APPROVED', 'REJECTED', 'INVOICED', 'PARTIALLY_DISPATCHED', 'DISPATCHED')
  AND submitted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_sales_orders_status_date ON sales_orders (status, order_date);

-- 2. Sales order item partial-dispatch tracking & tax/discount snapshot
ALTER TABLE sales_order_items
    ADD COLUMN IF NOT EXISTS dispatched_quantity NUMERIC(14, 4) NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS discount_amount NUMERIC(14, 2) NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS gst_rate NUMERIC(5, 2);

UPDATE sales_order_items soi
SET dispatched_quantity = soi.quantity
FROM sales_orders so
WHERE soi.sales_order_id = so.id
  AND so.status = 'DISPATCHED'
  AND soi.dispatched_quantity = 0;

-- 3. Immutable invoice snapshots & fulfilment tracking
ALTER TABLE invoices
    ADD COLUMN IF NOT EXISTS seller_name VARCHAR(150),
    ADD COLUMN IF NOT EXISTS seller_address VARCHAR(500),
    ADD COLUMN IF NOT EXISTS customer_name VARCHAR(150),
    ADD COLUMN IF NOT EXISTS customer_billing_address TEXT,
    ADD COLUMN IF NOT EXISTS terms_and_conditions VARCHAR(500),
    ADD COLUMN IF NOT EXISTS fulfilment_status VARCHAR(30) NOT NULL DEFAULT 'PENDING_DISPATCH';

UPDATE invoices i
SET customer_name = COALESCE(i.customer_name, c.name),
    customer_billing_address = COALESCE(i.customer_billing_address, c.billing_address),
    fulfilment_status = CASE
        WHEN i.status = 'CANCELLED' THEN 'CANCELLED'
        WHEN EXISTS (SELECT 1 FROM dispatches d WHERE d.invoice_id = i.id) THEN 'DISPATCHED'
        ELSE 'PENDING_DISPATCH'
    END
FROM customers c
WHERE i.customer_id = c.id;

ALTER TABLE invoice_items
    ADD COLUMN IF NOT EXISTS sales_order_item_id BIGINT REFERENCES sales_order_items(id),
    ADD COLUMN IF NOT EXISTS pack_label VARCHAR(60);

CREATE INDEX IF NOT EXISTS idx_invoices_fy_date ON invoices (financial_year, invoice_date);

-- 4. Support partial dispatch and DRAFT -> CONFIRMED dispatch workflow
ALTER TABLE dispatches
    DROP CONSTRAINT IF EXISTS dispatches_sales_order_id_key,
    DROP CONSTRAINT IF EXISTS dispatches_invoice_id_key;

ALTER TABLE dispatches
    ADD COLUMN IF NOT EXISTS status VARCHAR(30) NOT NULL DEFAULT 'CONFIRMED',
    ADD COLUMN IF NOT EXISTS confirmed_by BIGINT REFERENCES users(id),
    ADD COLUMN IF NOT EXISTS confirmed_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW();

UPDATE dispatches
SET confirmed_by = COALESCE(confirmed_by, dispatched_by),
    confirmed_at = COALESCE(confirmed_at, created_at)
WHERE status = 'CONFIRMED' AND confirmed_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_dispatches_order ON dispatches (sales_order_id, dispatch_date);
CREATE INDEX IF NOT EXISTS idx_dispatches_invoice ON dispatches (invoice_id, dispatch_date);

CREATE TABLE IF NOT EXISTS dispatch_items (
    id BIGSERIAL PRIMARY KEY,
    dispatch_id BIGINT NOT NULL REFERENCES dispatches(id) ON DELETE CASCADE,
    sales_order_item_id BIGINT NOT NULL REFERENCES sales_order_items(id),
    invoice_item_id BIGINT REFERENCES invoice_items(id),
    product_id BIGINT NOT NULL REFERENCES products(id),
    pack_size_id BIGINT REFERENCES product_pack_sizes(id),
    pack_label VARCHAR(60),
    unit_code VARCHAR(20) NOT NULL REFERENCES units_of_measure(code),
    quantity NUMERIC(14, 4) NOT NULL,
    stock_ledger_id BIGINT
);

CREATE INDEX IF NOT EXISTS idx_dispatch_items_dispatch ON dispatch_items (dispatch_id);
CREATE INDEX IF NOT EXISTS idx_dispatch_items_order_item ON dispatch_items (sales_order_item_id);
