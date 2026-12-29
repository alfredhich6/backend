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

## Next
1. Back up the production database before applying pending Flyway migrations, including V8.
2. Deploy the backend and verify the profile endpoints, Manager-only authorization, and public profile reads.
3. Verify the merged frontend Settings editor and public branding in a real browser against the deployed API.
4. Verify the merged Tables workflow against the deployed API, including V7 dine-in assignment.
5. Add audit events for security-sensitive Manager actions and API contract/end-to-end coverage.
6. Add backup/restore, migration, session secret rotation, and production deployment documentation.
