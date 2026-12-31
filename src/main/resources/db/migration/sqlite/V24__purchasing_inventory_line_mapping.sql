ALTER TABLE purchase_order_lines ADD COLUMN inventory_purchase_pack_id BLOB REFERENCES ingredient_purchase_packs(id) ON DELETE RESTRICT;
ALTER TABLE purchase_order_lines ADD COLUMN inventory_location_id BLOB REFERENCES inventory_locations(id) ON DELETE RESTRICT;
CREATE INDEX idx_po_lines_inventory_pack ON purchase_order_lines(inventory_purchase_pack_id);
CREATE INDEX idx_po_lines_inventory_location ON purchase_order_lines(inventory_location_id);
