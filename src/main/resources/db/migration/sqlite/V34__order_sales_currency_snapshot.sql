ALTER TABLE cafe_orders ADD COLUMN sales_currency TEXT;

UPDATE cafe_orders
SET sales_currency = COALESCE(
    (SELECT e.to_currency
       FROM inventory_currency_change_events e
      WHERE e.effective_at <= cafe_orders.created_at
      ORDER BY e.effective_at DESC, e.recorded_at DESC
      LIMIT 1),
    (SELECT e.from_currency
       FROM inventory_currency_change_events e
      ORDER BY e.effective_at ASC, e.recorded_at ASC
      LIMIT 1),
    (SELECT s.base_currency
       FROM inventory_costing_settings s
      WHERE s.id = 1)
);
