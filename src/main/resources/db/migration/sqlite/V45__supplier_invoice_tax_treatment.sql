ALTER TABLE supplier_invoices ADD COLUMN tax_treatment TEXT NOT NULL DEFAULT 'UNSPECIFIED';
UPDATE supplier_invoices SET tax_treatment = 'NONE' WHERE tax_amount = 0;
