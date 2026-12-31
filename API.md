# AI Cafe API

Base path: `/api/v1`

## First-run setup
- `GET /setup/status` — returns only `{"setupRequired":true|false}`.
- `POST /setup/manager` — creates the initial Manager exactly once. Body: `{"username":"owner","password":"at-least-12-characters"}`. Username: 3–32 ASCII letters/digits/dot/underscore/hyphen. Password: 12–72 characters and at most 72 UTF-8 bytes.
- The create endpoint accepts only a loopback socket peer address. It does not trust `Forwarded` or `X-Forwarded-For`. If deployed behind a reverse proxy, do not expose this path through that proxy; perform setup through an SSH local port-forward directly to the application.
- Obtain a CSRF token from `GET /security/csrf` and send it in the returned header on the setup POST. Session-backed CSRF protection is enabled.
- A durable database setup marker makes completion permanent, even if the Manager account is later removed. Later authorized staff administration may add additional Manager accounts.
- Success returns `{"status":"created"}`; repeat setup returns HTTP 409. No password, hash, staff record, or role is returned.

## Session authentication
Spring Security form login uses the HTTP session. The default login endpoint is `POST /login` with form fields `username` and `password`. CSRF protection remains enabled for state-changing requests. The authenticated principal receives the role stored by the server.

## Purchasing — purchase orders and delivery receiving (Manager-only)
All endpoints require an active Manager session. State-changing requests require CSRF.
- `GET /staff/purchasing/orders` — latest 200 purchase orders.
- `GET /staff/purchasing/orders/{id}` — purchase order details and line snapshots, including cumulative `receivedQuantity` and `outstandingQuantity` per line and derived `receivingStatus` (`NOT_RECEIVED`, `PARTIALLY_RECEIVED`, or `RECEIVED`).
- `POST /staff/purchasing/orders` — create a DRAFT using an active supplier, order date, optional expected delivery date, ISO currency, notes, and 1–100 free-description lines.
- `PUT /staff/purchasing/orders/{id}` — replace header and lines while status is DRAFT only.
- `POST /staff/purchasing/orders/{id}/submit` — submit a non-empty DRAFT, changing status to ORDERED.
- `POST /staff/purchasing/orders/{id}/cancel` — cancel a DRAFT or ORDERED order; a reason is required and retained.
- `POST /staff/purchasing/orders/{id}/receipts` — record a partial or final delivery. Body: `{"requestKey":"unique-retry-key","receivedAt":"2026-12-31T12:00:00Z","reference":"DN-100","notes":"Boxes checked","lines":[{"purchaseOrderLineId":"<uuid>","quantity":1.5}]}`. `receivedAt`, reference and notes are optional; requestKey and at least one positive line quantity are required.
- `GET /staff/purchasing/orders/{id}/receipts` — immutable receiving history for that order.
- A receipt can contain multiple order lines. A line cannot be received above its remaining outstanding quantity. Partial receipts remain open for further receiving; full receipt is reflected as `RECEIVED` in the derived receivingStatus while the order's submitted lifecycle status remains `ORDERED`.
- Request keys are idempotent: retrying the same key and payload returns the original receipt; reusing a key with a different payload returns HTTP 409. Order-level locking prevents concurrent over-receiving.
- Receipt records retain the received timestamp, reference, notes, actor and per-line delivered quantities. Receiving is independent of Inventory: this increment does not create stock movements or alter valuation. Optional Inventory mapping/stock receipt integration is a later increment.
- Purchase order lines remain free-description snapshots; they do not require Inventory ingredients or purchase packs. Tax is not guessed or calculated.

