-- ============================================================================
-- Order-to-Audit Manufacturing ERP Schema (PostgreSQL 15+)
-- ============================================================================

CREATE TABLE roles (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(50) NOT NULL UNIQUE,
    description VARCHAR(255) NOT NULL
);

CREATE TABLE users (
    id BIGSERIAL PRIMARY KEY,
    username VARCHAR(60) NOT NULL UNIQUE,
    full_name VARCHAR(120) NOT NULL,
    email VARCHAR(120) NOT NULL UNIQUE,
    phone VARCHAR(20),
    password_hash VARCHAR(255) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE user_roles (
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    role_id BIGINT NOT NULL REFERENCES roles(id) ON DELETE CASCADE,
    PRIMARY KEY (user_id, role_id)
);

CREATE TABLE units_of_measure (
    code VARCHAR(20) PRIMARY KEY,
    name VARCHAR(60) NOT NULL,
    category VARCHAR(30) NOT NULL, -- WEIGHT, VOLUME, COUNT
    base_unit_code VARCHAR(20) NOT NULL,
    conversion_to_base NUMERIC(18, 6) NOT NULL
);

-- ============================================================================
-- Customers & Suppliers
-- ============================================================================

CREATE TABLE customers (
    id BIGSERIAL PRIMARY KEY,
    code VARCHAR(40) NOT NULL UNIQUE,
    name VARCHAR(150) NOT NULL,
    customer_type VARCHAR(30) NOT NULL, -- RETAILER, DISTRIBUTOR
    gstin VARCHAR(20),
    state VARCHAR(80) NOT NULL,
    state_code VARCHAR(10) NOT NULL,
    phone VARCHAR(20),
    email VARCHAR(120),
    credit_limit NUMERIC(14, 2) NOT NULL DEFAULT 0,
    assigned_salesman_id BIGINT REFERENCES users(id),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE customer_addresses (
    id BIGSERIAL PRIMARY KEY,
    customer_id BIGINT NOT NULL REFERENCES customers(id) ON DELETE CASCADE,
    address_type VARCHAR(30) NOT NULL, -- BILLING, SHIPPING
    line1 VARCHAR(200) NOT NULL,
    line2 VARCHAR(200),
    city VARCHAR(80) NOT NULL,
    state VARCHAR(80) NOT NULL,
    pincode VARCHAR(15) NOT NULL,
    is_default BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE TABLE suppliers (
    id BIGSERIAL PRIMARY KEY,
    code VARCHAR(40) NOT NULL UNIQUE,
    name VARCHAR(150) NOT NULL,
    gstin VARCHAR(20),
    state VARCHAR(80) NOT NULL,
    state_code VARCHAR(10) NOT NULL,
    phone VARCHAR(20),
    email VARCHAR(120),
    address TEXT,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- ============================================================================
-- Products, Pack Sizes & Pricing
-- ============================================================================

CREATE TABLE products (
    id BIGSERIAL PRIMARY KEY,
    sku VARCHAR(50) NOT NULL UNIQUE,
    name VARCHAR(150) NOT NULL,
    category VARCHAR(60) NOT NULL,
    hsn_code VARCHAR(20) NOT NULL,
    gst_rate NUMERIC(5, 2) NOT NULL,
    base_selling_price NUMERIC(14, 2) NOT NULL,
    unit_code VARCHAR(20) NOT NULL REFERENCES units_of_measure(code),
    pack_weight_grams NUMERIC(12, 3),
    packets_per_carton INT NOT NULL DEFAULT 20,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE product_pack_sizes (
    id BIGSERIAL PRIMARY KEY,
    product_id BIGINT NOT NULL REFERENCES products(id) ON DELETE CASCADE,
    pack_label VARCHAR(60) NOT NULL,
    net_weight_grams NUMERIC(12, 3) NOT NULL,
    packets_per_carton INT NOT NULL DEFAULT 20,
    selling_price NUMERIC(14, 2) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    UNIQUE (product_id, pack_label)
);

CREATE TABLE product_prices (
    id BIGSERIAL PRIMARY KEY,
    product_id BIGINT NOT NULL REFERENCES products(id) ON DELETE CASCADE,
    price_list_name VARCHAR(60) NOT NULL DEFAULT 'STANDARD',
    unit_price NUMERIC(14, 2) NOT NULL,
    effective_from DATE NOT NULL,
    effective_to DATE,
    active BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE customer_prices (
    id BIGSERIAL PRIMARY KEY,
    customer_id BIGINT NOT NULL REFERENCES customers(id) ON DELETE CASCADE,
    product_id BIGINT NOT NULL REFERENCES products(id) ON DELETE CASCADE,
    custom_price NUMERIC(14, 2) NOT NULL,
    effective_from DATE NOT NULL,
    effective_to DATE,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    UNIQUE (customer_id, product_id, effective_from)
);

-- ============================================================================
-- Inventory & Ledger (Append-Only Traceable Stock)
-- ============================================================================

CREATE TABLE inventory_items (
    id BIGSERIAL PRIMARY KEY,
    code VARCHAR(50) NOT NULL UNIQUE,
    name VARCHAR(150) NOT NULL,
    item_type VARCHAR(30) NOT NULL, -- RAW_MATERIAL, PACKAGING_MATERIAL, WIP, FINISHED_GOOD
    unit_code VARCHAR(20) NOT NULL REFERENCES units_of_measure(code),
    reorder_level NUMERIC(14, 4) NOT NULL DEFAULT 0,
    product_id BIGINT UNIQUE REFERENCES products(id),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE stock_balances (
    inventory_item_id BIGINT PRIMARY KEY REFERENCES inventory_items(id) ON DELETE CASCADE,
    quantity_on_hand NUMERIC(14, 4) NOT NULL DEFAULT 0,
    avg_unit_cost NUMERIC(14, 4) NOT NULL DEFAULT 0,
    total_value NUMERIC(14, 2) NOT NULL DEFAULT 0,
    version BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE stock_ledger (
    id BIGSERIAL PRIMARY KEY,
    inventory_item_id BIGINT NOT NULL REFERENCES inventory_items(id),
    transaction_type VARCHAR(40) NOT NULL, -- OPENING, PURCHASE_RECEIPT, PRODUCTION_ISSUE, PACKAGING_CONSUMPTION, PACKAGING_WASTAGE, PRODUCTION_OUTPUT, DISPATCH, ADJUSTMENT_IN, ADJUSTMENT_OUT
    quantity_delta NUMERIC(14, 4) NOT NULL,
    balance_after NUMERIC(14, 4) NOT NULL,
    unit_code VARCHAR(20) NOT NULL REFERENCES units_of_measure(code),
    unit_cost NUMERIC(14, 4) NOT NULL DEFAULT 0,
    total_cost NUMERIC(14, 2) NOT NULL DEFAULT 0,
    source_doc_type VARCHAR(40) NOT NULL, -- OPENING_SEED, PURCHASE, PRODUCTION_RUN, INVOICE_DISPATCH, STOCK_ADJUSTMENT
    source_doc_id BIGINT NOT NULL,
    source_doc_number VARCHAR(60) NOT NULL,
    transaction_date DATE NOT NULL,
    created_by BIGINT REFERENCES users(id),
    remarks VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_stock_ledger_item_date ON stock_ledger (inventory_item_id, transaction_date, id);
CREATE INDEX idx_stock_ledger_source ON stock_ledger (source_doc_type, source_doc_id);

CREATE TABLE stock_adjustments (
    id BIGSERIAL PRIMARY KEY,
    adjustment_number VARCHAR(50) NOT NULL UNIQUE,
    inventory_item_id BIGINT NOT NULL REFERENCES inventory_items(id),
    adjustment_type VARCHAR(20) NOT NULL, -- INCREASE, DECREASE
    quantity NUMERIC(14, 4) NOT NULL,
    unit_code VARCHAR(20) NOT NULL REFERENCES units_of_measure(code),
    reason VARCHAR(255) NOT NULL,
    adjustment_date DATE NOT NULL,
    created_by BIGINT NOT NULL REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- ============================================================================
-- Purchases
-- ============================================================================

CREATE TABLE purchases (
    id BIGSERIAL PRIMARY KEY,
    purchase_number VARCHAR(50) NOT NULL UNIQUE,
    supplier_id BIGINT NOT NULL REFERENCES suppliers(id),
    purchase_date DATE NOT NULL,
    supplier_invoice_no VARCHAR(60),
    subtotal NUMERIC(14, 2) NOT NULL DEFAULT 0,
    tax_amount NUMERIC(14, 2) NOT NULL DEFAULT 0,
    total_amount NUMERIC(14, 2) NOT NULL DEFAULT 0,
    status VARCHAR(30) NOT NULL, -- DRAFT, RECEIVED
    received_at TIMESTAMPTZ,
    received_by BIGINT REFERENCES users(id),
    created_by BIGINT NOT NULL REFERENCES users(id),
    notes VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE purchase_items (
    id BIGSERIAL PRIMARY KEY,
    purchase_id BIGINT NOT NULL REFERENCES purchases(id) ON DELETE CASCADE,
    inventory_item_id BIGINT NOT NULL REFERENCES inventory_items(id),
    quantity NUMERIC(14, 4) NOT NULL,
    unit_code VARCHAR(20) NOT NULL REFERENCES units_of_measure(code),
    unit_rate NUMERIC(14, 4) NOT NULL,
    line_total NUMERIC(14, 2) NOT NULL,
    batch_number VARCHAR(60),
    expiry_date DATE
);

-- ============================================================================
-- Bill of Materials (BOM)
-- ============================================================================

CREATE TABLE bill_of_materials (
    id BIGSERIAL PRIMARY KEY,
    product_id BIGINT NOT NULL REFERENCES products(id),
    version_number INT NOT NULL,
    batch_size NUMERIC(12, 4) NOT NULL DEFAULT 1,
    expected_output_qty NUMERIC(14, 4) NOT NULL,
    output_unit_code VARCHAR(20) NOT NULL REFERENCES units_of_measure(code),
    effective_date DATE NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    notes VARCHAR(500),
    created_by BIGINT REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (product_id, version_number)
);

CREATE TABLE bom_items (
    id BIGSERIAL PRIMARY KEY,
    bom_id BIGINT NOT NULL REFERENCES bill_of_materials(id) ON DELETE CASCADE,
    inventory_item_id BIGINT NOT NULL REFERENCES inventory_items(id),
    item_role VARCHAR(30) NOT NULL, -- RAW_MATERIAL, PACKAGING_MATERIAL
    standard_qty NUMERIC(14, 4) NOT NULL,
    unit_code VARCHAR(20) NOT NULL REFERENCES units_of_measure(code),
    UNIQUE (bom_id, inventory_item_id)
);

-- ============================================================================
-- Production Runs, Issues, Output & Expenses
-- ============================================================================

CREATE TABLE production_runs (
    id BIGSERIAL PRIMARY KEY,
    run_number VARCHAR(50) NOT NULL UNIQUE,
    product_id BIGINT NOT NULL REFERENCES products(id),
    bom_id BIGINT NOT NULL REFERENCES bill_of_materials(id),
    batch_size NUMERIC(12, 4) NOT NULL,
    production_date DATE NOT NULL,
    expected_output_qty NUMERIC(14, 4) NOT NULL,
    actual_good_output NUMERIC(14, 4),
    damaged_output_qty NUMERIC(14, 4) DEFAULT 0,
    raw_material_wastage_qty NUMERIC(14, 4) DEFAULT 0,
    damaged_packaging_qty NUMERIC(14, 4) DEFAULT 0,
    cartons_used NUMERIC(14, 4) DEFAULT 0,
    yield_variance_pct NUMERIC(8, 2),
    yield_alert BOOLEAN NOT NULL DEFAULT FALSE,
    consumption_alert BOOLEAN NOT NULL DEFAULT FALSE,
    status VARCHAR(30) NOT NULL, -- CREATED, MATERIALS_ISSUED, POSTED
    supervisor_id BIGINT NOT NULL REFERENCES users(id),
    posted_at TIMESTAMPTZ,
    posted_by BIGINT REFERENCES users(id),
    notes VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE material_issues (
    id BIGSERIAL PRIMARY KEY,
    production_run_id BIGINT NOT NULL REFERENCES production_runs(id) ON DELETE CASCADE,
    inventory_item_id BIGINT NOT NULL REFERENCES inventory_items(id),
    item_role VARCHAR(30) NOT NULL, -- RAW_MATERIAL, PACKAGING_MATERIAL
    planned_qty NUMERIC(14, 4) NOT NULL,
    issued_qty NUMERIC(14, 4) NOT NULL DEFAULT 0,
    wastage_qty NUMERIC(14, 4) NOT NULL DEFAULT 0,
    unit_code VARCHAR(20) NOT NULL REFERENCES units_of_measure(code),
    variance_qty NUMERIC(14, 4) NOT NULL DEFAULT 0,
    variance_pct NUMERIC(8, 2) NOT NULL DEFAULT 0,
    variance_flagged BOOLEAN NOT NULL DEFAULT FALSE,
    unit_cost NUMERIC(14, 4) NOT NULL DEFAULT 0,
    total_cost NUMERIC(14, 2) NOT NULL DEFAULT 0,
    confirmed BOOLEAN NOT NULL DEFAULT FALSE,
    confirmed_at TIMESTAMPTZ,
    UNIQUE (production_run_id, inventory_item_id)
);

CREATE TABLE production_outputs (
    id BIGSERIAL PRIMARY KEY,
    production_run_id BIGINT NOT NULL REFERENCES production_runs(id) ON DELETE CASCADE,
    good_output_qty NUMERIC(14, 4) NOT NULL,
    damaged_output_qty NUMERIC(14, 4) NOT NULL DEFAULT 0,
    raw_wastage_qty NUMERIC(14, 4) NOT NULL DEFAULT 0,
    damaged_pouches_qty NUMERIC(14, 4) NOT NULL DEFAULT 0,
    cartons_used_qty NUMERIC(14, 4) NOT NULL DEFAULT 0,
    recorded_by BIGINT NOT NULL REFERENCES users(id),
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    remarks VARCHAR(500)
);

CREATE TABLE production_expenses (
    id BIGSERIAL PRIMARY KEY,
    production_run_id BIGINT NOT NULL REFERENCES production_runs(id) ON DELETE CASCADE,
    expense_type VARCHAR(30) NOT NULL, -- LABOUR, GAS_POWER, OTHER
    description VARCHAR(255) NOT NULL,
    amount NUMERIC(14, 2) NOT NULL,
    recorded_by BIGINT NOT NULL REFERENCES users(id),
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- ============================================================================
-- Sales Orders, GST Invoices, Credit Notes & Dispatches
-- ============================================================================

CREATE TABLE sales_orders (
    id BIGSERIAL PRIMARY KEY,
    order_number VARCHAR(50) NOT NULL UNIQUE,
    customer_id BIGINT NOT NULL REFERENCES customers(id),
    salesman_id BIGINT NOT NULL REFERENCES users(id),
    order_date DATE NOT NULL,
    status VARCHAR(30) NOT NULL, -- SUBMITTED, APPROVED, REJECTED, INVOICED, DISPATCHED
    subtotal NUMERIC(14, 2) NOT NULL DEFAULT 0,
    estimated_tax NUMERIC(14, 2) NOT NULL DEFAULT 0,
    estimated_total NUMERIC(14, 2) NOT NULL DEFAULT 0,
    idempotency_key VARCHAR(100) UNIQUE,
    rejection_reason VARCHAR(500),
    approved_by BIGINT REFERENCES users(id),
    approved_at TIMESTAMPTZ,
    notes VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_sales_orders_salesman ON sales_orders (salesman_id, order_date);
CREATE INDEX idx_sales_orders_customer ON sales_orders (customer_id, order_date);

CREATE TABLE sales_order_items (
    id BIGSERIAL PRIMARY KEY,
    sales_order_id BIGINT NOT NULL REFERENCES sales_orders(id) ON DELETE CASCADE,
    product_id BIGINT NOT NULL REFERENCES products(id),
    quantity NUMERIC(14, 4) NOT NULL,
    unit_code VARCHAR(20) NOT NULL REFERENCES units_of_measure(code),
    unit_price NUMERIC(14, 2) NOT NULL,
    line_subtotal NUMERIC(14, 2) NOT NULL
);

CREATE TABLE invoices (
    id BIGSERIAL PRIMARY KEY,
    invoice_number VARCHAR(50) NOT NULL UNIQUE,
    financial_year VARCHAR(15) NOT NULL,
    invoice_date DATE NOT NULL,
    sales_order_id BIGINT NOT NULL UNIQUE REFERENCES sales_orders(id),
    customer_id BIGINT NOT NULL REFERENCES customers(id),
    seller_gstin VARCHAR(20) NOT NULL,
    seller_state VARCHAR(80) NOT NULL,
    seller_state_code VARCHAR(10) NOT NULL,
    customer_gstin VARCHAR(20),
    place_of_supply VARCHAR(80) NOT NULL,
    place_of_supply_code VARCHAR(10) NOT NULL,
    is_inter_state BOOLEAN NOT NULL,
    taxable_total NUMERIC(14, 2) NOT NULL,
    cgst_total NUMERIC(14, 2) NOT NULL DEFAULT 0,
    sgst_total NUMERIC(14, 2) NOT NULL DEFAULT 0,
    igst_total NUMERIC(14, 2) NOT NULL DEFAULT 0,
    grand_total NUMERIC(14, 2) NOT NULL,
    allocated_amount NUMERIC(14, 2) NOT NULL DEFAULT 0,
    credit_note_amount NUMERIC(14, 2) NOT NULL DEFAULT 0,
    status VARCHAR(30) NOT NULL, -- POSTED, PARTIALLY_PAID, PAID, CANCELLED
    created_by BIGINT NOT NULL REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_invoices_customer_date ON invoices (customer_id, invoice_date);

CREATE TABLE invoice_items (
    id BIGSERIAL PRIMARY KEY,
    invoice_id BIGINT NOT NULL REFERENCES invoices(id) ON DELETE CASCADE,
    product_id BIGINT NOT NULL REFERENCES products(id),
    hsn_code VARCHAR(20) NOT NULL,
    description VARCHAR(200) NOT NULL,
    quantity NUMERIC(14, 4) NOT NULL,
    unit_code VARCHAR(20) NOT NULL REFERENCES units_of_measure(code),
    unit_price NUMERIC(14, 2) NOT NULL,
    taxable_value NUMERIC(14, 2) NOT NULL,
    gst_rate NUMERIC(5, 2) NOT NULL,
    cgst_amount NUMERIC(14, 2) NOT NULL DEFAULT 0,
    sgst_amount NUMERIC(14, 2) NOT NULL DEFAULT 0,
    igst_amount NUMERIC(14, 2) NOT NULL DEFAULT 0,
    line_total NUMERIC(14, 2) NOT NULL
);

CREATE TABLE credit_notes (
    id BIGSERIAL PRIMARY KEY,
    credit_note_number VARCHAR(50) NOT NULL UNIQUE,
    invoice_id BIGINT NOT NULL REFERENCES invoices(id),
    credit_date DATE NOT NULL,
    amount NUMERIC(14, 2) NOT NULL,
    reason VARCHAR(500) NOT NULL,
    created_by BIGINT NOT NULL REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE dispatches (
    id BIGSERIAL PRIMARY KEY,
    dispatch_number VARCHAR(50) NOT NULL UNIQUE,
    sales_order_id BIGINT NOT NULL UNIQUE REFERENCES sales_orders(id),
    invoice_id BIGINT NOT NULL UNIQUE REFERENCES invoices(id),
    dispatch_date DATE NOT NULL,
    vehicle_number VARCHAR(40),
    transporter_name VARCHAR(120),
    dispatched_by BIGINT NOT NULL REFERENCES users(id),
    remarks VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- ============================================================================
-- Payments & Allocations
-- ============================================================================

CREATE TABLE payments (
    id BIGSERIAL PRIMARY KEY,
    payment_number VARCHAR(50) NOT NULL UNIQUE,
    customer_id BIGINT NOT NULL REFERENCES customers(id),
    payment_date DATE NOT NULL,
    amount NUMERIC(14, 2) NOT NULL,
    payment_mode VARCHAR(30) NOT NULL, -- CASH, UPI, NEFT, CHEQUE
    reference_number VARCHAR(100),
    recorded_by BIGINT NOT NULL REFERENCES users(id),
    notes VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE payment_allocations (
    id BIGSERIAL PRIMARY KEY,
    payment_id BIGINT NOT NULL REFERENCES payments(id) ON DELETE CASCADE,
    invoice_id BIGINT NOT NULL REFERENCES invoices(id),
    allocated_amount NUMERIC(14, 2) NOT NULL,
    UNIQUE (payment_id, invoice_id)
);

-- ============================================================================
-- Costing & Overhead Allocation
-- ============================================================================

CREATE TABLE costing_records (
    id BIGSERIAL PRIMARY KEY,
    production_run_id BIGINT NOT NULL UNIQUE REFERENCES production_runs(id),
    raw_material_cost NUMERIC(14, 2) NOT NULL,
    packaging_cost NUMERIC(14, 2) NOT NULL,
    labour_cost NUMERIC(14, 2) NOT NULL DEFAULT 0,
    gas_power_cost NUMERIC(14, 2) NOT NULL DEFAULT 0,
    other_overhead_cost NUMERIC(14, 2) NOT NULL DEFAULT 0,
    total_production_cost NUMERIC(14, 2) NOT NULL,
    good_output_qty NUMERIC(14, 4) NOT NULL,
    cost_per_packet NUMERIC(14, 4) NOT NULL,
    selling_price_per_packet NUMERIC(14, 2) NOT NULL,
    estimated_margin_per_packet NUMERIC(14, 4) NOT NULL,
    estimated_margin_pct NUMERIC(8, 2) NOT NULL,
    valuation_method VARCHAR(60) NOT NULL,
    allocation_rule VARCHAR(255) NOT NULL,
    calculated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE overhead_allocations (
    id BIGSERIAL PRIMARY KEY,
    costing_record_id BIGINT NOT NULL REFERENCES costing_records(id) ON DELETE CASCADE,
    expense_category VARCHAR(40) NOT NULL,
    allocated_amount NUMERIC(14, 2) NOT NULL,
    basis VARCHAR(255) NOT NULL
);

-- ============================================================================
-- Audit Log
-- ============================================================================

CREATE TABLE audit_logs (
    id BIGSERIAL PRIMARY KEY,
    entity_type VARCHAR(60) NOT NULL,
    entity_id BIGINT NOT NULL,
    action VARCHAR(40) NOT NULL,
    actor_username VARCHAR(60) NOT NULL,
    details TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_audit_logs_entity ON audit_logs (entity_type, entity_id);
CREATE INDEX idx_audit_logs_created ON audit_logs (created_at DESC);
