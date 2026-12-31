# Purchasing — first increment
## Purchase Orders foundation
- Reuses the existing Finance supplier directory; no duplicate supplier records.
- Orders include supplier, order date, optional expected delivery date, currency, notes, and up to 100 free-description lines.
- Lines snapshot description, quantity, unit, unit price, and calculated line total. They do not require Inventory ingredients or purchase packs.
- Orders are created as DRAFT, can be edited only while DRAFT, submitted to become ORDERED, and cancelled with a required reason.
- Submitted and cancelled orders are immutable in this increment.
- Manager-only API, CSRF-protected writes, decimal-safe BigDecimal arithmetic, forward-only SQLite and PostgreSQL migrations.
## Explicitly deferred
- Delivery receiving and partial receiving.
- Linking received lines to Inventory purchase packs/ingredients.
- Stock ledger and moving weighted-average updates.
- Supplier invoice matching, credits, and AP aging.
- Attachments and email transmission.
## API
All endpoints require an active Manager session. State-changing requests require CSRF.
- GET /api/v1/staff/purchasing/orders — latest 200 orders.
- GET /api/v1/staff/purchasing/orders/{id} — order detail.
- POST /api/v1/staff/purchasing/orders — create a DRAFT.
- PUT /api/v1/staff/purchasing/orders/{id} — replace header and lines while DRAFT.
- POST /api/v1/staff/purchasing/orders/{id}/submit — submit a non-empty draft.
- POST /api/v1/staff/purchasing/orders/{id}/cancel — cancel a DRAFT or ORDERED order with a reason.
Line total is quantity × unit price rounded HALF_UP to two decimal places. Order total is the sum of stored line totals. Tax is not guessed or calculated; supplier invoice tax is captured separately by the existing expense bill workflow.
