ALTER TABLE supplier_invoices ADD COLUMN tax_treatment VARCHAR(24) NOT NULL DEFAULT 'UNSPECIFIED';
UPDATE supplier_invoices SET tax_treatment = 'NONE' WHERE tax_amount = 0;
ALTER TABLE supplier_invoices ALTER COLUMN tax_treatment SET DEFAULT 'NONE';
