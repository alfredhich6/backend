# Backend status

## Completed and merged
- Spring Boot API foundation, PostgreSQL configuration, and Flyway schema.
- Public menu reads and customer order submission/receipt lookup.
- One-time loopback-only first Manager setup, session authentication, CSRF, and BCrypt password hashing.
- Manager staff-account APIs with live database authorization checks and lockout safeguards.
- Manager menu category/item administration, validation, availability, and public-menu filtering. PostgreSQL-backed CI passed before merge.

## In progress: staff order and kitchen workflow
- Added an explicit order state machine: RECEIVED → ACCEPTED → PREPARING → READY → COMPLETED.
- Cancellation is allowed only from RECEIVED or ACCEPTED; invalid transitions return HTTP 409.
- Added a staff queue endpoint with optional status filtering and oldest-first ordering.
- STAFF and MANAGER roles can operate the order queue; authorization checks the live database account state on every request.
- Added a PostgreSQL constraint and queue index, plus integration tests for access control, filtering, line items, transitions, and deactivated sessions.
- Await PostgreSQL-backed CI before merge.

## Deployment constraint
Keep `/api/v1/setup/**` blocked at public proxies. Initial setup must be performed from loopback or through an SSH local port-forward.

## Next
1. Pass CI for order lifecycle and kitchen workflow, then merge.
2. Add table/service state and kitchen workflow enhancements (notes, preparation timing, station routing).
3. Add audit events for security-sensitive Manager actions.
4. Add API contract and end-to-end tests for real frontend workflows.
