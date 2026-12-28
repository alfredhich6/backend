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

## Deployment constraint
Keep `/api/v1/setup/**` blocked at public proxies. Initial setup must be performed from loopback or through an SSH local port-forward. Set `CORS_ALLOWED_ORIGINS` to the exact frontend origin; `application.yml` maps it to `app.cors.allowed-origins`. Never use a wildcard with credentials.

- Staff operations dashboard (`GET /api/v1/staff/dashboard`) provides UTC-day order totals, completed order value, active queue, status breakdown, table/seat occupancy, and the six most recent orders for active STAFF/MANAGER sessions. Dashboard totals use database aggregation rather than loading the full order history.

## Next
1. Verify the merged frontend Tables workflow in a real browser against the deployed API, including V7 migration and dine-in order assignment.
2. Add audit events for security-sensitive Manager actions.
3. Add API contract and end-to-end tests for real frontend workflows.
4. Add backup/restore, migration, session secret rotation, and production deployment documentation.
