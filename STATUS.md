# Backend status

## Completed and merged
- Spring Boot API foundation, PostgreSQL configuration, and Flyway schema.
- Public menu reads and customer order submission/receipt lookup.
- One-time loopback-only first Manager setup, session authentication, CSRF, and BCrypt password hashing.
- Manager staff-account APIs with live database authorization checks and lockout safeguards.
- Manager menu category/item administration, validation, availability, and public-menu filtering.
- Staff order lifecycle and kitchen queue: oldest-first queue, status filtering, server-enforced transitions, cancellation rules, and PostgreSQL integration tests.
- Credentialed CORS support for the configured frontend origin across `/api/**` and Spring Security `/login` and `/logout`, including CSRF preflight headers (PR #7; CI passed and merged).

## In progress
- Table service workflow in PR: Flyway V5 creates persistent café tables; staff endpoints list, create, and update table service state; STAFF and MANAGER access is checked against the live active account record. Supported states: AVAILABLE, OCCUPIED, RESERVED.

## Deployment constraint
Keep `/api/v1/setup/**` blocked at public proxies. Initial setup must be performed from loopback or through an SSH local port-forward. Set `CORS_ALLOWED_ORIGINS` to the exact frontend origin; `application.yml` maps it to `app.cors.allowed-origins`. Never use a wildcard with credentials.

## Next
1. Merge the table service backend and frontend integrations only after both CI suites pass.
2. Add audit events for security-sensitive Manager actions.
3. Add API contract and end-to-end tests for real frontend workflows.
4. Add backup/restore, migration, session secret rotation, and production deployment documentation.
