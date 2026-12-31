ALTER TABLE order_adjustments ADD COLUMN reversal_of_id UUID;
ALTER TABLE order_adjustments DROP CONSTRAINT order_adjustments_adjustment_type_check;
ALTER TABLE order_adjustments
    ADD CONSTRAINT order_adjustments_adjustment_type_check
    CHECK (adjustment_type IN ('DISCOUNT', 'DISCOUNT_REVERSAL'));
ALTER TABLE order_adjustments DROP CONSTRAINT order_adjustments_method_check;
ALTER TABLE order_adjustments
    ADD CONSTRAINT order_adjustments_method_check
    CHECK (method IN ('FIXED', 'PERCENTAGE', 'REVERSAL'));
CREATE UNIQUE INDEX uq_order_adjustments_reversal_of_id ON order_adjustments(reversal_of_id);
