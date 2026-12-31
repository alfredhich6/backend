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

## Existing public endpoints
- `GET /system/status`
- `GET /menu/categories` — active categories only, ordered by sort order and name.
- `GET /menu/items` — available items in active categories only.
- `POST /orders` — submit a customer order; the server calculates the total from current menu prices.
- `GET /orders/{publicId}` — public receipt and current order status.


## Café profile settings
- `GET /system/profile` — public café display name, tagline, optional contact email, phone, address, and last-updated timestamp. Empty contact fields are returned as null.
- `GET /staff/settings` — read the persisted café profile; requires an active Manager session.
- `PUT /staff/settings` — update the profile with a valid CSRF token. Body: `{"displayName":"Corner Café","tagline":"Fresh coffee, kind people","contactEmail":"hello@example.com","contactPhone":"+49 221 123456","address":"Main Street 4"}`. Contact fields may be empty strings to hide them from the public site. Name and tagline are required. The server validates field lengths and email format.
- Profile data is stored in SQLite by the fresh-install Flyway baseline. It does not alter historical order totals, menu prices, or sales metrics.

## Manager staff administration
All routes below require an authenticated session with the server-assigned MANAGER role and a valid CSRF token for state-changing requests.
- `GET /staff/users` — list account ID, username, role, active state, and creation time; never returns password hashes.
- `POST /staff/users` — create an account. Body: `{"username":"barista","password":"at-least-12-characters","role":"STAFF"}`.
- `PATCH /staff/users/{id}/active` — body: `{"active":true}`.
- `PATCH /staff/users/{id}/role` — body: `{"role":"MANAGER"}`.
- A Manager cannot deactivate or demote themselves, and the last active Manager cannot be removed or demoted.

## Manager menu administration
All routes below require an active Manager session and CSRF protection for writes. These endpoints are under `/staff/menu/**`.
- `GET /staff/menu/categories` — list all categories, including inactive categories, with sort order and active state.
- `POST /staff/menu/categories` — create a category. Body: `{"name":"Coffee","sortOrder":10,"active":true}`.
- `PUT /staff/menu/categories/{id}` — update name, sort order, and active state using the same body.
- `GET /staff/menu/items` — list all menu items with category, price, and availability.
- `POST /staff/menu/items` — create an item. Body: `{"categoryId":"uuid","name":"Flat White","description":"Espresso and milk","price":3.50,"available":true}`.
- `PUT /staff/menu/items/{id}` — replace the editable item fields using the same body.
- `PATCH /staff/menu/items/{id}/availability` — body: `{"available":false}`.
- Names and descriptions are length-limited; prices must be non-negative with at most two decimal places. Items can only be assigned to active categories. An inactive category or unavailable item is omitted from the public menu. Existing records are deactivated/hidden rather than hard-deleted.

## Staff operations dashboard
- `GET /staff/dashboard` — active STAFF and MANAGER sessions only. Returns server-generated UTC-day order count, completed order value total, active and all-time order counts, counts by every order status, table counts by status, total/occupied seats, and the six most recent orders. Values are calculated with database aggregates and a bounded recent-order query. The value includes completed order totals only; it is not payment reconciliation or collected revenue. `generatedAt` is the server snapshot time.

## Staff order and kitchen workflow
These endpoints require an active STAFF or MANAGER account. The server re-checks the current database role and active state on every request. Writes require a valid CSRF token.
- `GET /staff/orders` — list orders oldest first, including line-item snapshots, current status, `createdAt`, and `updatedAt`. `updatedAt` starts at order creation and changes after every accepted status transition.
- `GET /staff/orders?status=RECEIVED` — optionally filter by one lifecycle status. The Orders and Kitchen workspaces additionally support client-side search, status filters, workload totals, newest-first display, and manual refresh.
- `PATCH /staff/orders/{publicId}/status` — advance the order lifecycle. Ordinary transitions use `{"status":"ACCEPTED"}`. Completing an order requires an explicit payment decision in the same request:
  - Payment received: `{"status":"COMPLETED","payment":{"paid":true,"method":"CASH","amount":12.50}}`.
  - Payment not received: `{"status":"COMPLETED","payment":{"paid":false}}`. The order becomes operationally complete but remains `UNPAID` and visible as an outstanding balance.
- Tender methods are `CASH`, `CARD` (an external card terminal), and `OTHER`. The initial version records one full tender only; the amount must equal the order total. Partial and split tenders require the later tender-ledger increment. The app does not process cards, store card credentials, or connect to a payment gateway.
- The order lifecycle remains `RECEIVED → ACCEPTED → PREPARING → READY → COMPLETED`. Payment is a recorded financial fact, not a new order status. An order may be cancelled from `RECEIVED` or `ACCEPTED` only. Invalid transitions or missing/invalid completion confirmation return HTTP 409; an unknown order returns 404.
- There is no separate payment-recording endpoint. Payment confirmation is submitted only as part of the existing completion action.
- Public receipt lookup remains read-only. Customers cannot change order status. Receipt responses include `paymentStatus`, `paymentMethod`, `paidAmount`, and `paidAt`.

## Staff table service and dine-in assignments
These endpoints require an active STAFF or MANAGER session. State-changing requests require a valid CSRF token.
- `GET /staff/tables` — list persisted tables with label, seat capacity, service status, and last update time.
- `POST /staff/tables` — create a table. Body: `{"label":"Window 1","seats":2}`. Labels are case-insensitively unique; capacity is 1–20 seats.
- `PATCH /staff/tables/{id}/status` — set `AVAILABLE`, `OCCUPIED`, or `RESERVED`. The server rejects releasing or reserving a table while active orders remain assigned.
- `PATCH /staff/orders/{publicId}/table` — assign an active dine-in order to a table. Body: `{"tableId":"uuid"}`; send `{"tableId":null}` to unassign it. Assignment marks an available table occupied. Reserved tables reject walk-in assignment. Only active DINE_IN orders can be assigned.
- Staff order and public receipt responses include nullable `tableId`, which is updated by the table-assignment workflow. Completing or cancelling an order releases its assigned table to `AVAILABLE` only when no other active order remains assigned to that table.

## Database and deployment
The Windows default is a fresh SQLite database at `C:\\ProgramData\\AICafe\\Data\\ai-cafe.db`. The API creates the parent directory at startup and SQLite creates the file; Flyway applies the SQLite baseline and Hibernate validates the schema. No PostgreSQL data is imported or modified. Set `AICAFE_DB_PATH` to override the full database file path. Run one backend process per SQLite file and keep the data directory on a local disk, not a network share. Set `CORS_ALLOWED_ORIGINS` to exact trusted browser origins. Credentialed CORS is configured directly in the Spring Security filter chain so headers are applied before authentication/authorization (including HTTP 401 responses). It covers the versioned API and Spring Security `/login` and `/logout` endpoints. The server allows the `X-CSRF-TOKEN` header for browser writes; never use a wildcard origin with credentials. Do not enable forwarded headers unless the deployment has a deliberately configured trusted-proxy boundary.

## Windows installer configuration
- Install/use a Java 21 runtime.
- The first startup creates the SQLite directory and file if the running account has write permission. For a restricted `ProgramData` directory, run `scripts/prepare-windows-data.ps1` elevated once and grant access to the exact Windows service identity with `-RunAs`.
- Set `AICAFE_DB_PATH` only when a different full file path is required. Back up the database file and its WAL files while the application is stopped or use a consistent SQLite backup method.
- Optionally set `PORT` (defaults to 8080).
- Set `CORS_ALLOWED_ORIGINS` only to exact browser origins that genuinely need cross-origin access. Prefer serving the UI and API on the same origin.
- Keep `/api/v1/setup/**` private; use a local connection or SSH local port-forward for first-run setup.


## Trusted staff terminals (Manager-authorized)
All terminal-management routes require an active Manager identity and CSRF protection for writes, except current-terminal status/logout which are available to active STAFF and MANAGER identities.
- `POST /staff/terminals` — authorize this browser/workstation and assign it to an existing active account. Body: `{"label":"Front counter","assignedStaffUserId":"<staff-user-uuid>"}`. The response contains safe metadata only; the raw credential is set once as an HttpOnly `AICAFE_TERMINAL` cookie.
- `GET /staff/terminals` — list terminal label, assigned account, creation/last-use/expiry and revocation timestamps. Never returns token hashes or credentials.
- `DELETE /staff/terminals/{id}` — revoke a terminal immediately. Its next request using the cookie receives HTTP 401.
- `GET /staff/terminals/current` — report the authenticated account, its current database role, and whether this browser currently has a valid terminal credential.
- `POST /staff/terminals/logout` — revoke the current terminal credential and clear its cookie. A browser-only cookie clear is not a substitute for server-side revocation.
- Enrollment requires an already authenticated active Manager, selects an existing active STAFF or MANAGER account, and invalidates the Manager's current HTTP session after issuing the terminal cookie. This prevents that pre-enrollment session ID from remaining as a fallback if the terminal cookie is later removed.
- Terminal credentials are 256-bit random values. Only SHA-256 hashes are stored. The cookie is HttpOnly, SameSite=Lax, scoped to `/api/v1/staff`, and expires after 30 days (configurable with `app.staff-terminal.ttl-days`). It is Secure on direct HTTPS requests; deployments behind TLS-terminating proxies must set `app.staff-terminal.cookie-secure=true` (or `STAFF_TERMINAL_COOKIE_SECURE=true`).
- A present invalid, expired, or revoked terminal cookie fails closed with HTTP 401 and does not fall back to a session. Every terminal-authenticated API request re-checks the assigned account's active state and STAFF/MANAGER role in the database. Deactivation therefore blocks the next request.
- CSRF protection and exact-origin credentialed CORS remain enabled. Do not expose staff APIs publicly. For cross-site frontend/API hosting, review cookie SameSite/Secure policy and use HTTPS; the default Lax policy is intended for same-site deployments and local localhost development.
- The terminal identity is a named existing account for auditability. No shared anonymous staff identity, password storage, payment credentials, or online payment processing is involved.


## Inventory management and manual stock receipts

Inventory is usable without supplier or Purchasing records. All routes below require an authenticated STAFF or MANAGER session; state-changing requests require CSRF protection. Ingredient and stock-location administration and stock movements are part of Inventory itself.

- `GET /staff/inventory/ingredients` and `POST /staff/inventory/ingredients` — list/create ingredients with a canonical base unit (`G`, `KG`, `ML`, `L`, or `EACH`).
- `GET /staff/inventory/locations` and `POST /staff/inventory/locations` — list/create stock locations.
- `GET /staff/inventory/balances` and `GET /staff/inventory/movements` — read current quantities and the append-only movement ledger.
- `POST /staff/inventory/manual-receipts` — record physical stock received outside the application, without a supplier, purchase pack, or purchase order. Body: `{"requestId":"<uuid>","ingredientId":"<uuid>","locationId":"<uuid>","quantityBase":2000,"totalValue":40.00,"reference":"optional","reason":"Manually recorded delivery"}`. `totalValue` is optional and, when supplied, must be a positive amount in the current inventory valuation base currency. Omit it when the cost is unknown; physical quantity is still recorded, but valuation remains unvalued/out of sync rather than assigning an estimated cost.
- `POST /staff/inventory/waste`, `POST /staff/inventory/transfers`, and `POST /staff/inventory/counts` — record waste, inter-location transfers, and physical counts with required reasons.
- `GET /staff/inventory/valuation/settings`, `GET /staff/inventory/valuation/balances`, `GET /staff/inventory/valuation/events`, and `POST /staff/inventory/valuation/opening` — read valuation settings/balances/history and establish a Manager-controlled opening valuation for existing ledger stock.

Manual receipt total values update the same per-ingredient/location moving weighted average as other evidence-backed priced receipts. Request IDs make stock operations idempotent. Unknown costs are never inferred. Supplier-linked receipt and supplier-price endpoints remain available as an optional Purchasing integration; they are not prerequisites for Inventory-only operation.

## Daily sales and Manager closeout

All routes below are Manager-only and write operations require the existing CSRF token. A business day is defined by a calendar date plus an explicit IANA time-zone ID; calculations use local midnight boundaries converted to instants, including daylight-saving changes.

- `GET /staff/finance/daily-summary?businessDate=2026-12-29&timeZone=Europe%2FBerlin` — live summary for completed orders whose completion timestamp falls within that business day. Returns completed order count, paid/unpaid order counts, gross sales, cash/card/other recorded tenders, unpaid balance, opening float and expected cash only after a drawer has been opened.
- `POST /staff/finance/closeouts/open` — open the café-wide daily cash session. Body: `{"businessDate":"2026-12-29","timeZone":"Europe/Berlin","openingCash":100.00}`. Only one closeout can exist for a date/time-zone pair.
- `POST /staff/finance/closeouts/{id}/close` — record counted cash and the externally reported card-terminal batch total, then lock a reconciliation snapshot. Body: `{"countedCash":250.00,"externalCardBatchTotal":425.00,"varianceReason":"...","notes":"..."}`. A reason is mandatory if cash or card variance is non-zero. The response records expected cash (opening float + cash tenders), cash variance, and terminal variance.
- `GET /staff/finance/closeouts` — latest 30 daily closeouts with their reconciliation summaries.

Sales are based on completed-order timestamps, not order-placement timestamps. Gross sales include completed orders whether paid or unpaid; unpaid balance is reported separately. Tender totals use only the payment amounts recorded at order completion. CASH, CARD (external terminal), and OTHER are separate. No refunds, discounts, tax, tips, expenses, COGS, labor or profit are inferred because those source records are not yet implemented. This first increment supports one café-wide drawer/closeout per business date and time zone; it does not allocate tenders to multiple tills.

A closed record is immutable in this increment; no reopen or adjustment API exists yet. If later same-day activity is recorded, the daily summary flags `activityAfterCloseout=true` while preserving the locked snapshot. A controlled, audited reopen/late-activity workflow is required before production accounting use.


### Finance overview and BI reporting (Manager-only)
- `GET /staff/finance/overview?fromDate=2026-12-01&toDate=2026-12-29&timeZone=Europe%2FBerlin` — returns a date-range aggregate, one daily row per local business date (including zero-sales dates), and source-level completed-order rows for drill-down/export.
- Metrics include completed-order count, paid/unpaid order counts, gross completed sales, recorded CASH/CARD/OTHER tenders, and unpaid balance. Sales are attributed by the completion timestamp (`updated_at`) interpreted in the supplied IANA time zone.
- Cancelled and non-completed orders are excluded. Paid tender values come only from recorded order payment fields. The endpoint does not calculate discounts, refunds, tax, tips, expenses, COGS, labor, margin or profit.
- Inclusive date range is limited to 366 days. To keep the detail dataset complete and bounded, requests containing more than 5,000 completed orders are rejected; narrow the reporting period rather than presenting a partial total.
- Source rows expose public order reference, café-local business date, completion timestamp, order type, total, payment state/method, collected amount and unpaid balance. The endpoint is Manager-only and read-only.


### Sales and menu analytics (Manager-only)
- `GET /staff/finance/sales-analysis?fromDate=2026-12-01&toDate=2026-12-29&timeZone=Europe%2FBerlin` — returns completed-order gross sales, completed order count, units sold, sales by historical menu category, sales by menu item, and sales by order channel.
- Category and item totals are calculated from order-line quantity multiplied by the unit-price snapshot captured when the order was placed. Channel totals use completed order totals. Cancelled and unfinished orders are excluded.
- New order lines store category ID and category name snapshots, so later menu category renames/reassignments do not rewrite historical category reporting. Existing order lines have no category snapshot and are grouped under `Unattributed (legacy orders)`; item and channel analytics remain available for those orders.
- The endpoint uses the same inclusive local-date range and IANA time-zone boundaries as Finance overview, with a 366-day maximum and 5,000 completed-order maximum. It rejects oversized reports rather than returning partial results.
- Discounts, refunds, tax, tips, item cost, COGS, margin and profit are not included because the application does not yet record those source events.


## Purchasing — purchase orders (Manager-only)
All endpoints require an active Manager session. State-changing requests require CSRF.
- GET /staff/purchasing/orders — latest 200 purchase orders.
- GET /staff/purchasing/orders/{id} — purchase order details and line snapshots.
- POST /staff/purchasing/orders — create a DRAFT using an active supplier, order date, optional expected delivery date, ISO currency, notes, and 1–100 free-description lines.
- PUT /staff/purchasing/orders/{id} — replace header and lines while status is DRAFT only.
- POST /staff/purchasing/orders/{id}/submit — submit a non-empty DRAFT, changing status to ORDERED.
- POST /staff/purchasing/orders/{id}/cancel — cancel a DRAFT or ORDERED order; a reason is required and retained.
- Each line records description, quantity, unit, unit price, and line total. Line total is quantity × unit price rounded HALF_UP to two decimals; order total is the sum of stored line totals.
- Purchase order lines do not require Inventory ingredients or purchase packs. Tax is not guessed. Delivery receiving, partial receipts, inventory movements, invoice matching and AP aging are separate follow-on increments.


## Purchasing — delivery receiving (Manager-only)
All endpoints require an active Manager session. State-changing requests require CSRF.
- `GET /staff/purchasing/orders/{id}` includes each line's cumulative `receivedQuantity` and `outstandingQuantity`, plus a derived `receivingStatus` of `NOT_RECEIVED`, `PARTIALLY_RECEIVED`, or `RECEIVED`.
- `POST /staff/purchasing/orders/{id}/receipts` records a partial or final delivery. Body: `{"requestKey":"unique-retry-key","receivedAt":"2026-12-31T12:00:00Z","reference":"DN-100","notes":"Boxes checked","lines":[{"purchaseOrderLineId":"<uuid>","quantity":1.5}]}`. Received date, reference and notes are optional; requestKey and at least one positive delivered line are required.
- `GET /staff/purchasing/orders/{id}/receipts` returns the immutable receiving history for that order.
- A receipt may include multiple purchase-order lines. The backend rejects quantities above each line's outstanding balance. Partial receipts remain open for further receiving; full receipt is reflected in the derived receivingStatus while the submitted order status remains ORDERED.
- Request keys are idempotent. Retrying the same key and payload returns the original receipt; reusing a key with a different payload returns HTTP 409. Order-level locking prevents concurrent over-receiving.
- Each receipt stores its timestamp, reference, notes, actor and delivered line quantities. This increment is independent of Inventory and creates no stock movements or valuation changes. Optional Inventory mapping and stock receipt integration will be a separate increment.
