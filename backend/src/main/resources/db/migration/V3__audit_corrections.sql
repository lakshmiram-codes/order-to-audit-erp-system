-- ============================================================================
-- V3: Audit Corrections (FY Sequences, Ledger Immutability, BOM Packaging Rules, Pack Sizes)
-- ============================================================================

-- Priority 2B: Database-backed financial-year invoice sequence
CREATE TABLE invoice_sequences (
    financial_year VARCHAR(15) PRIMARY KEY,
    next_number BIGINT NOT NULL
);

INSERT INTO invoice_sequences (financial_year, next_number)
SELECT financial_year, COUNT(*)
FROM invoices
GROUP BY financial_year
ON CONFLICT (financial_year) DO NOTHING;

-- Priority 3D: Enforce append-only stock_ledger at database level
CREATE OR REPLACE FUNCTION prevent_stock_ledger_mutation()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'stock_ledger is append-only; UPDATE and DELETE operations are prohibited';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_stock_ledger_immutable
BEFORE UPDATE OR DELETE ON stock_ledger
FOR EACH ROW
EXECUTE FUNCTION prevent_stock_ledger_mutation();

-- Priority 4: BOM-driven packaging consumption rule (replaces hard-coded item name matching)
ALTER TABLE bom_items
    ADD COLUMN packaging_rule VARCHAR(30) NOT NULL DEFAULT 'BOM_PROPORTIONAL';

-- Backfill existing seeded benchmark BOM packaging items cleanly by item code
UPDATE bom_items bi
SET packaging_rule = 'UNIT_PACK'
FROM inventory_items ii
WHERE bi.inventory_item_id = ii.id AND ii.code = 'PKG-POUCH-200G';

UPDATE bom_items bi
SET packaging_rule = 'OUTER_CARTON'
FROM inventory_items ii
WHERE bi.inventory_item_id = ii.id AND ii.code = 'PKG-CARTON';

-- Priority 5: Multi-pack-size inventory & sales support
ALTER TABLE inventory_items
    DROP CONSTRAINT IF EXISTS inventory_items_product_id_key;

ALTER TABLE inventory_items
    ADD COLUMN pack_size_id BIGINT UNIQUE REFERENCES product_pack_sizes(id);

ALTER TABLE production_runs
    ADD COLUMN pack_size_id BIGINT REFERENCES product_pack_sizes(id);

ALTER TABLE sales_order_items
    ADD COLUMN pack_size_id BIGINT REFERENCES product_pack_sizes(id),
    ADD COLUMN pack_label VARCHAR(60);

ALTER TABLE invoice_items
    ADD COLUMN pack_size_id BIGINT REFERENCES product_pack_sizes(id);

-- Link existing seeded 200 g pack size to existing finished good inventory item
UPDATE inventory_items ii
SET pack_size_id = pps.id
FROM product_pack_sizes pps
WHERE ii.product_id = pps.product_id
  AND ii.item_type = 'FINISHED_GOOD'
  AND ii.pack_size_id IS NULL;
