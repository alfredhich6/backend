# Initial API contract
Base path: `/api/v1`.

## System
- `GET /system/status`: service status and timestamp.

## Public menu
- `GET /menu/categories`: active categories ordered by sort order.
- `GET /menu/items`: available items in active categories. Prices are decimal numbers.

## Public orders
- `POST /orders`: create an order from available menu item IDs. The server resolves item names and prices from the database and calculates the total.
- `GET /orders/{publicId}`: retrieve a receipt using the opaque UUID returned when the order is created.

Order type must be `DINE_IN`, `TAKEAWAY`, or `DELIVERY`. Quantities must be 1–50. The server rejects unavailable menu items and never trusts client-supplied prices.

No menu data is seeded. The menu remains empty until a manager securely adds real menu records. Staff/manager operations are not yet exposed.

## CORS
Set `CORS_ALLOWED_ORIGINS` to a comma-separated allowlist of exact frontend origins. Do not use `*` in production.