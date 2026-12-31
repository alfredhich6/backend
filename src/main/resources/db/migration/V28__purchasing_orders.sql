CREATE TABLE purchase_orders (
 id UUID PRIMARY KEY, supplier_id UUID NOT NULL REFERENCES suppliers(id) ON DELETE RESTRICT,
 order_date DATE NOT NULL, expected_delivery_date DATE, currency VARCHAR(3) NOT NULL,
 status VARCHAR(20) NOT NULL CHECK(status IN ('DRAFT','ORDERED','CANCELLED')), notes VARCHAR(1000),
 created_at TIMESTAMP WITH TIME ZONE NOT NULL, updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
 created_by VARCHAR(32) NOT NULL, submitted_at TIMESTAMP WITH TIME ZONE, cancelled_at TIMESTAMP WITH TIME ZONE,
 cancellation_reason VARCHAR(500), version BIGINT NOT NULL DEFAULT 0,
 CHECK(expected_delivery_date IS NULL OR expected_delivery_date >= order_date),
 CHECK((status='ORDERED' AND submitted_at IS NOT NULL) OR status<>'ORDERED'),
 CHECK((status='CANCELLED' AND cancelled_at IS NOT NULL AND cancellation_reason IS NOT NULL) OR status<>'CANCELLED')
);
CREATE INDEX idx_purchase_orders_created ON purchase_orders(created_at DESC);
CREATE INDEX idx_purchase_orders_supplier ON purchase_orders(supplier_id);
CREATE INDEX idx_purchase_orders_status ON purchase_orders(status);
CREATE TABLE purchase_order_lines (
 id UUID PRIMARY KEY, purchase_order_id UUID NOT NULL REFERENCES purchase_orders(id) ON DELETE CASCADE,
 line_number INTEGER NOT NULL, description VARCHAR(200) NOT NULL,
 quantity NUMERIC(18,6) NOT NULL CHECK(quantity>0), unit VARCHAR(30) NOT NULL,
 unit_price NUMERIC(14,2) NOT NULL CHECK(unit_price>=0), line_total NUMERIC(18,2) NOT NULL CHECK(line_total>=0),
 UNIQUE(purchase_order_id,line_number)
);
