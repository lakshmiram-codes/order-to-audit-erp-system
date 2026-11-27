-- ============================================================================
-- V11: Phase 9 Source Audit Corrections
--   1. Payment reversal audit trail & soft allocation reversal
--   2. Invoice due dates for overdue ageing
--   3. GST credit note tax-component breakdown (taxable, CGST, SGST, IGST)
--   4. Costing record provisional/finalized lock & planned vs actual variance
-- ============================================================================

-- 1. Payment Reversal Support (Never delete financial records)
ALTER TABLE payments
    ADD COLUMN IF NOT EXISTS status VARCHAR(30) NOT NULL DEFAULT 'RECORDED',
    ADD COLUMN IF NOT EXISTS reversal_reason VARCHAR(500),
    ADD COLUMN IF NOT EXISTS reversed_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS reversed_by BIGINT REFERENCES users(id);

ALTER TABLE payment_allocations
    ADD COLUMN IF NOT EXISTS reversed BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS reversed_at TIMESTAMPTZ;

CREATE INDEX IF NOT EXISTS idx_payments_customer_status_date
    ON payments (customer_id, status, payment_date);

-- 2. Invoice Due Date for Receivable Ageing
ALTER TABLE invoices
    ADD COLUMN IF NOT EXISTS due_date DATE;

UPDATE invoices i
SET due_date = i.invoice_date + COALESCE(
    substring(COALESCE(c.payment_terms, '') FROM '([0-9]+)')::int,
    CASE
        WHEN LOWER(COALESCE(c.payment_terms, '')) LIKE '%cash%'
          OR LOWER(COALESCE(c.payment_terms, '')) LIKE '%immediate%'
          OR LOWER(COALESCE(c.payment_terms, '')) LIKE '%cod%'
          OR LOWER(COALESCE(c.payment_terms, '')) LIKE '%advance%'
        THEN 0
        ELSE 30
    END
)
FROM customers c
WHERE i.customer_id = c.id
  AND i.due_date IS NULL;

CREATE INDEX IF NOT EXISTS idx_invoices_due_date_status
    ON invoices (due_date, status);

-- 3. Tax-Component-Aware Credit Notes
ALTER TABLE credit_notes
    ADD COLUMN IF NOT EXISTS taxable_amount NUMERIC(14, 2) NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS cgst_amount NUMERIC(14, 2) NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS sgst_amount NUMERIC(14, 2) NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS igst_amount NUMERIC(14, 2) NOT NULL DEFAULT 0;

UPDATE credit_notes cn
SET cgst_amount = ROUND((i.cgst_total * cn.amount) / NULLIF(i.grand_total, 0), 2),
    sgst_amount = ROUND((i.sgst_total * cn.amount) / NULLIF(i.grand_total, 0), 2),
    igst_amount = ROUND((i.igst_total * cn.amount) / NULLIF(i.grand_total, 0), 2),
    taxable_amount = cn.amount
        - ROUND((i.cgst_total * cn.amount) / NULLIF(i.grand_total, 0), 2)
        - ROUND((i.sgst_total * cn.amount) / NULLIF(i.grand_total, 0), 2)
        - ROUND((i.igst_total * cn.amount) / NULLIF(i.grand_total, 0), 2)
FROM invoices i
WHERE cn.invoice_id = i.id
  AND i.grand_total > 0
  AND cn.taxable_amount = 0
  AND cn.amount > 0;

CREATE INDEX IF NOT EXISTS idx_credit_notes_date ON credit_notes (credit_date);

-- 4. Costing Finalization & Planned vs Actual Variance
ALTER TABLE costing_records
    ADD COLUMN IF NOT EXISTS status VARCHAR(30) NOT NULL DEFAULT 'PROVISIONAL',
    ADD COLUMN IF NOT EXISTS planned_production_cost NUMERIC(14, 2) NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS cost_variance_amount NUMERIC(14, 2) NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS cost_variance_pct NUMERIC(8, 2) NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS finalized_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS finalized_by BIGINT REFERENCES users(id);

CREATE INDEX IF NOT EXISTS idx_costing_records_status ON costing_records (status);
