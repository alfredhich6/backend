# API contract (initial)
Base path: `/api/v1`.

- `GET /system/status`: service status and timestamp.
- `GET /menu/categories`: active menu categories in display order.
- `GET /menu/items`: available items belonging to active categories.

The menu endpoints return empty arrays until a manager securely creates menu data. No fabricated sample data is seeded.

CORS: set `CORS_ALLOWED_ORIGINS` to exact frontend origins separated by commas. Do not use wildcard origins in production.

Staff login, protected management endpoints, and public order submission are subsequent milestones.