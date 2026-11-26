-- ============================================================================
-- V6: Phase 4 Master Data Management Enhancements
-- Preserves V1-V5 and existing seeded benchmark records.
-- ============================================================================

ALTER TABLE customers
    ADD COLUMN IF NOT EXISTS pan VARCHAR(15),
    ADD COLUMN IF NOT EXISTS contact_person VARCHAR(120),
    ADD COLUMN IF NOT EXISTS billing_address TEXT,
    ADD COLUMN IF NOT EXISTS shipping_address TEXT,
    ADD COLUMN IF NOT EXISTS city VARCHAR(80),
    ADD COLUMN IF NOT EXISTS pincode VARCHAR(15),
    ADD COLUMN IF NOT EXISTS country VARCHAR(80) NOT NULL DEFAULT 'India',
    ADD COLUMN IF NOT EXISTS payment_terms VARCHAR(100) NOT NULL DEFAULT 'Net 30';

UPDATE customers c
SET billing_address = ca.line1,
    city = ca.city,
    pincode = ca.pincode,
    shipping_address = COALESCE(c.shipping_address, ca.line1)
FROM customer_addresses ca
WHERE ca.customer_id = c.id
  AND ca.is_default = TRUE
  AND c.billing_address IS NULL;

ALTER TABLE suppliers
    ADD COLUMN IF NOT EXISTS contact_person VARCHAR(120),
    ADD COLUMN IF NOT EXISTS pincode VARCHAR(15),
    ADD COLUMN IF NOT EXISTS payment_terms VARCHAR(100) NOT NULL DEFAULT 'Net 30',
    ADD COLUMN IF NOT EXISTS supplier_category VARCHAR(40) NOT NULL DEFAULT 'RAW_MATERIAL';

ALTER TABLE products
    ADD COLUMN IF NOT EXISTS product_type VARCHAR(30) NOT NULL DEFAULT 'FINISHED_GOOD',
    ADD COLUMN IF NOT EXISTS description TEXT,
    ADD COLUMN IF NOT EXISTS reorder_level NUMERIC(14, 4) NOT NULL DEFAULT 20;

ALTER TABLE product_pack_sizes
    ADD COLUMN IF NOT EXISTS unit_code VARCHAR(20) NOT NULL DEFAULT 'packet' REFERENCES units_of_measure(code);

ALTER TABLE product_prices
    ADD COLUMN IF NOT EXISTS pack_size_id BIGINT REFERENCES product_pack_sizes(id) ON DELETE SET NULL;

ALTER TABLE customer_prices
    ADD COLUMN IF NOT EXISTS pack_size_id BIGINT REFERENCES product_pack_sizes(id) ON DELETE SET NULL;

ALTER TABLE customer_prices
    DROP CONSTRAINT IF EXISTS customer_prices_customer_id_product_id_effective_from_key;

CREATE INDEX IF NOT EXISTS idx_product_prices_lookup
    ON product_prices (product_id, pack_size_id, active, effective_from);

CREATE INDEX IF NOT EXISTS idx_customer_prices_lookup
    ON customer_prices (customer_id, product_id, pack_size_id, active, effective_from);
