# Backend status

## Completed and merged
- Spring Boot API foundation, PostgreSQL configuration, and Flyway schema.
- Public menu reads and customer order submission/receipt lookup.
- One-time loopback-only first Manager setup, session authentication, CSRF, and BCrypt password hashing.
- Manager staff-account APIs with live database authorization checks and lockout safeguards.
- Manager menu category/item administration, validation, availability, and public-menu filtering.
- Staff order lifecycle and kitchen queue: oldest-first queue, status filtering, server-enforced transitions, cancellation rules, and PostgreSQL integration tests.
- Credentialed CORS support for the configured frontend origin across `/api/**` and Spring Security `/login` and `/logout`, including CSRF preflight headers (PR #7; CI passed and merged).
- Persistent table service workflow (PR #9; CI passed and merged): Flyway V5 table storage, case-insensitive unique labels, seat limits, authenticated staff list/create/status endpoints, and AVAILABLE/OCCUPIED/RESERVED states.
- Dine-in table assignment (PR #12; CI passed and merged): Flyway V7 order-to-table reference, active dine-in assignment endpoint, automatic OCCUPIED state on assignment, and server-side protection against releasing/reserving tables with active assigned orders.
- Staff operations dashboard (PR #10; CI passed and merged): protected `GET /api/v1/staff/dashboard` with database-aggregated UTC-day orders, completed order value, active queue, all-time status counts, table/seat occupancy, and six recent orders.
- Café profile settings (PR #13; CI passed and merged): Flyway V8 singleton profile row with safe defaults; public `GET /api/v1/system/profile`; Manager-only `GET/PUT /api/v1/staff/settings`; validation and PostgreSQL integration tests.

## Deployment constraint
Keep `/api/v1/setup/**` blocked at public proxies. Initial setup must be performed from loopback or through an SSH local port-forward. Set `CORS_ALLOWED_ORIGINS` to the exact frontend origin; `application.yml` maps it to `app.cors.allowed-origins`. Never use a wildcard with credentials.

- Staff operations dashboard (`GET /api/v1/staff/dashboard`) provides UTC-day order totals, completed order value, active queue, status breakdown, table/seat occupancy, and the six most recent orders for active STAFF/MANAGER sessions. Dashboard totals use database aggregation rather than loading the full order history.
- Public café profile reads expose only display name, tagline, optional public contact details, and update timestamp. Profile writes require Manager authorization and CSRF.

## SQLite migration (merged)
- Backend PR #14 merged the fresh-install SQLite baseline and Windows file database configuration. Existing PostgreSQL data is intentionally not imported.
- A fresh-install SQLite baseline is being added for the complete current schema through the café profile, table assignments, and order timestamps. Existing PostgreSQL migrations are retained but are not used by the SQLite configuration.
- Windows default file: `C:\\ProgramData\\AICafe\\Data\\ai-cafe.db`; startup creates the parent directory, and SQLite creates the file. `AICAFE_DB_PATH` overrides the full path.
- The SQLite cutover intentionally starts empty; no PostgreSQL data import or PostgreSQL database changes are part of this work.
- Integration tests are being moved to SQLite and the CI PostgreSQL service is being removed.

## Customer and staff ordering enhancement (merged; backend PR #15 and frontend PR #35; CI passed)
- Manager-controlled `allow_customer_orders` setting: anonymous customer submissions can be switched off, while active Staff and Managers can always submit.
- Public dine-in submissions must include an available table ID; the server validates the table and marks it occupied.
- When a dine-in order is cancelled or completed, its table is automatically returned to AVAILABLE only when no other active order is assigned to it; this runs in the same transaction as the order status update.
- Public available-table read endpoint supports the customer checkout selector.
- Staff order entry uses the same POST /api/v1/orders endpoint and shared order queue.
- Fresh SQLite schema receives the V2 setting migration; the PostgreSQL migration history also has V9 for compatibility.
- Customer receipt lookup remains by opaque public UUID; the frontend persists the active UUID locally and polls its status.

## Next
1. Run backend integration tests and CI for the ordering-control branch.
2. Review and merge only after CI passes.
3. Prepare the Windows data-directory ACL for the account that will run the backend; use the provided PowerShell helper for a ProgramData installation.
4. Back up the old PostgreSQL database separately before retiring it; it remains untouched by this code change.
5. Deploy the SQLite build on Windows only after explicit production approval; verify setup, customer/staff orders, tables, dashboard, and Settings.
6. Add backup/restore, session secret rotation, and production deployment documentation.


## Order payment recording (in progress)
- Added persisted payment status, method, amount, and timestamp to orders.
- Active Staff and Managers can record one full payment as CASH, CARD, or OTHER through the protected staff order workflow; the server records the order total as the paid amount.
- Cancelled orders cannot be paid, and duplicate payment attempts are rejected. Payment state is included in staff order responses and public receipt status.
- Added matching PostgreSQL V10 and SQLite V3 migrations plus integration tests for recording, duplicate prevention, cancellation, receipt visibility, and anonymous access.
- This records payments collected outside the app (for example, cash or an external card terminal); it does not process cards or connect to a payment gateway.
