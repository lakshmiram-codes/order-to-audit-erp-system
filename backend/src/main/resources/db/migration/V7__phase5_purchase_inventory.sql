-- ============================================================================
-- V7: Phase 5 Purchase & Inventory Management Enhancements
-- Preserves V1-V6, existing records, and append-only stock_ledger triggers.
-- ============================================================================

ALTER TABLE purchases
    ADD COLUMN IF NOT EXISTS supplier_invoice_date DATE,
    ADD COLUMN IF NOT EXISTS received_date DATE;

ALTER TABLE purchase_items
    ADD COLUMN IF NOT EXISTS base_quantity NUMERIC(14, 4),
    ADD COLUMN IF NOT EXISTS remarks VARCHAR(255);

UPDATE purchase_items pi
SET base_quantity = pi.quantity
WHERE pi.base_quantity IS NULL;

ALTER TABLE stock_adjustments
    ADD COLUMN IF NOT EXISTS reason_code VARCHAR(40) NOT NULL DEFAULT 'OTHER',
    ADD COLUMN IF NOT EXISTS remarks VARCHAR(500);

CREATE INDEX IF NOT EXISTS idx_purchases_status_date
    ON purchases (status, purchase_date DESC);

CREATE INDEX IF NOT EXISTS idx_purchases_supplier_date
    ON purchases (supplier_id, purchase_date DESC);

CREATE INDEX IF NOT EXISTS idx_stock_ledger_source_type
    ON stock_ledger (source_doc_type, source_doc_id, transaction_type);
