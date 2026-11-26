-- Reference Roles
INSERT INTO roles (name, description) VALUES
('SALESMAN', 'Field sales representative creating orders and viewing own sales'),
('ADMIN', 'Factory admin managing orders, masters, GST invoices, dispatch, and payments'),
('PRODUCTION_SUPERVISOR', 'Floor supervisor managing BOM, material issues, and production runs'),
('ACCOUNTANT_AUDITOR', 'Read-only auditor accessing registers, GST summaries, ledgers, and exports'),
('OWNER', 'Business owner viewing executive KPIs, variance alerts, costing, and receivables');

-- Units of Measure
INSERT INTO units_of_measure (code, name, category, base_unit_code, conversion_to_base) VALUES
('kg', 'Kilogram', 'WEIGHT', 'g', 1000.000000),
('g', 'Gram', 'WEIGHT', 'g', 1.000000),
('litre', 'Litre', 'VOLUME', 'ml', 1000.000000),
('ml', 'Millilitre', 'VOLUME', 'ml', 1.000000),
('piece', 'Piece', 'COUNT', 'piece', 1.000000),
('packet', 'Packet', 'COUNT', 'packet', 1.000000),
('carton', 'Carton', 'COUNT', 'packet', 20.000000);
