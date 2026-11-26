-- ============================================================================
-- V8: Phase 6 Bill of Materials (BOM) Management
-- Additive migration preserving V1-V7 and existing production references.
-- ============================================================================

ALTER TABLE bill_of_materials
    ADD COLUMN IF NOT EXISTS bom_code VARCHAR(60),
    ADD COLUMN IF NOT EXISTS pack_size_id BIGINT REFERENCES product_pack_sizes(id),
    ADD COLUMN IF NOT EXISTS status VARCHAR(30) NOT NULL DEFAULT 'DRAFT',
    ADD COLUMN IF NOT EXISTS effective_until DATE,
    ADD COLUMN IF NOT EXISTS description VARCHAR(500),
    ADD COLUMN IF NOT EXISTS updated_by BIGINT REFERENCES users(id),
    ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW();

-- Backfill existing seeded/historical BOM headers cleanly
UPDATE bill_of_materials b
SET bom_code = 'BOM-' || UPPER(p.sku),
    status = CASE WHEN b.active THEN 'ACTIVE' ELSE 'INACTIVE' END,
    description = COALESCE(b.description, b.notes),
    updated_by = COALESCE(b.updated_by, b.created_by),
    updated_at = COALESCE(b.updated_at, b.created_at)
FROM products p
WHERE b.product_id = p.id
  AND (b.bom_code IS NULL OR b.bom_code = '');

UPDATE bill_of_materials b
SET pack_size_id = pps.id
FROM product_pack_sizes pps
WHERE b.product_id = pps.product_id
  AND b.pack_size_id IS NULL
  AND (SELECT COUNT(*) FROM product_pack_sizes x WHERE x.product_id = b.product_id) = 1;

ALTER TABLE bill_of_materials
    ALTER COLUMN bom_code SET NOT NULL;

ALTER TABLE bill_of_materials
    DROP CONSTRAINT IF EXISTS bill_of_materials_product_id_version_number_key;

ALTER TABLE bill_of_materials
    ADD CONSTRAINT uq_bom_code_version UNIQUE (bom_code, version_number);

CREATE UNIQUE INDEX IF NOT EXISTS uq_bom_product_pack_version
    ON bill_of_materials (product_id, COALESCE(pack_size_id, 0), version_number);

-- Concurrency-safe database invariant: at most ONE ACTIVE BOM per (product_id, pack_size_id)
CREATE UNIQUE INDEX IF NOT EXISTS uq_bom_single_active_per_product_pack
    ON bill_of_materials (product_id, COALESCE(pack_size_id, 0))
    WHERE status = 'ACTIVE';

CREATE INDEX IF NOT EXISTS idx_bom_product_status
    ON bill_of_materials (product_id, status);

ALTER TABLE bom_items
    ADD COLUMN IF NOT EXISTS base_qty NUMERIC(14, 4),
    ADD COLUMN IF NOT EXISTS remarks VARCHAR(255),
    ADD COLUMN IF NOT EXISTS created_at TIMESTAMPTZ NOT NULL DEFAULT NOW();

UPDATE bom_items bi
SET base_qty = COALESCE(
        (SELECT ROUND(bi.standard_qty * u_src.conversion_to_base / u_dst.conversion_to_base, 4)
         FROM inventory_items ii
         JOIN units_of_measure u_src ON u_src.code = bi.unit_code
         JOIN units_of_measure u_dst ON u_dst.code = ii.unit_code
         WHERE ii.id = bi.inventory_item_id
           AND u_src.base_unit_code = u_dst.base_unit_code),
        bi.standard_qty
    )
WHERE bi.base_qty IS NULL;

ALTER TABLE bom_items
    ALTER COLUMN base_qty SET NOT NULL;
