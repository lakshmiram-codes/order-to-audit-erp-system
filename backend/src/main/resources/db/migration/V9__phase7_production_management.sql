-- ============================================================================
-- V9: Phase 7 Production Management Enhancements
-- Additive migration preserving V1-V8, existing production records, and stock_ledger immutability.
-- ============================================================================

ALTER TABLE production_runs
    ADD COLUMN IF NOT EXISTS bom_version_number INT,
    ADD COLUMN IF NOT EXISTS expected_output_unit_code VARCHAR(20) REFERENCES units_of_measure(code),
    ADD COLUMN IF NOT EXISTS planned_start_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS started_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS completed_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS actuals_recorded BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    ADD COLUMN IF NOT EXISTS updated_by BIGINT REFERENCES users(id);

UPDATE production_runs pr
SET bom_version_number = COALESCE(pr.bom_version_number, b.version_number),
    expected_output_unit_code = COALESCE(pr.expected_output_unit_code, b.output_unit_code),
    actuals_recorded = CASE WHEN pr.status = 'POSTED' THEN TRUE ELSE pr.actuals_recorded END,
    completed_at = COALESCE(pr.completed_at, pr.posted_at),
    updated_by = COALESCE(pr.updated_by, pr.posted_by, pr.supervisor_id)
FROM bill_of_materials b
WHERE pr.bom_id = b.id
  AND (pr.bom_version_number IS NULL OR pr.expected_output_unit_code IS NULL);

CREATE INDEX IF NOT EXISTS idx_production_runs_status_date
    ON production_runs (status, production_date DESC);

CREATE INDEX IF NOT EXISTS idx_production_runs_product_pack
    ON production_runs (product_id, pack_size_id);

ALTER TABLE material_issues
    ADD COLUMN IF NOT EXISTS bom_item_id BIGINT REFERENCES bom_items(id),
    ADD COLUMN IF NOT EXISTS material_name_snapshot VARCHAR(150),
    ADD COLUMN IF NOT EXISTS planned_base_qty NUMERIC(14, 4),
    ADD COLUMN IF NOT EXISTS actual_consumed_qty NUMERIC(14, 4) NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS returned_qty NUMERIC(14, 4) NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS actual_base_qty NUMERIC(14, 4) NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS remarks VARCHAR(255);

UPDATE material_issues mi
SET material_name_snapshot = COALESCE(mi.material_name_snapshot, ii.name),
    planned_base_qty = COALESCE(
        mi.planned_base_qty,
        (SELECT ROUND(mi.planned_qty * u_src.conversion_to_base / u_dst.conversion_to_base, 4)
         FROM units_of_measure u_src
         JOIN units_of_measure u_dst ON u_dst.code = ii.unit_code
         WHERE u_src.code = mi.unit_code
           AND u_src.base_unit_code = u_dst.base_unit_code),
        mi.planned_qty
    ),
    actual_consumed_qty = CASE WHEN mi.confirmed THEN mi.issued_qty ELSE mi.actual_consumed_qty END,
    actual_base_qty = CASE WHEN mi.confirmed THEN mi.issued_qty ELSE mi.actual_base_qty END
FROM inventory_items ii
WHERE mi.inventory_item_id = ii.id
  AND mi.material_name_snapshot IS NULL;

ALTER TABLE production_outputs
    ADD COLUMN IF NOT EXISTS product_id BIGINT REFERENCES products(id),
    ADD COLUMN IF NOT EXISTS pack_size_id BIGINT REFERENCES product_pack_sizes(id),
    ADD COLUMN IF NOT EXISTS unit_code VARCHAR(20) REFERENCES units_of_measure(code);

UPDATE production_outputs po
SET product_id = COALESCE(po.product_id, pr.product_id),
    pack_size_id = COALESCE(po.pack_size_id, pr.pack_size_id),
    unit_code = COALESCE(po.unit_code, pr.expected_output_unit_code, p.unit_code)
FROM production_runs pr
JOIN products p ON p.id = pr.product_id
WHERE po.production_run_id = pr.id
  AND po.product_id IS NULL;
