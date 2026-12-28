# Backend status

## Completed
- Spring Boot API foundation, PostgreSQL configuration, and Flyway schema.
- Public menu reads and customer order submission/receipt lookup.
- One-time loopback-only first Manager setup, session authentication, CSRF, and BCrypt password hashing.
- Manager staff-account APIs: list, create, role change, activation/deactivation; safe DTOs omit password hashes.
- Manager staff protections: prevent self-lockout and removal of the last active Manager; re-check the live database role and active state on each staff API request.

## Current milestone: Manager menu management
- Added Manager-only category list/create/update APIs, including sort order and active/inactive state.
- Added Manager-only menu item list/create/update/availability APIs.
- Validates names, descriptions, prices, and category assignment; refuses to create or move items into inactive categories.
- Public menu continues to expose only active categories and available items.
- Existing records are hidden/deactivated rather than hard-deleted.
- PostgreSQL integration tests cover role restrictions, menu CRUD, invalid prices, inactive categories, and public-menu filtering.
- Do not mark complete until GitHub Actions Maven verification passes.

## Known deployment constraint
When running behind a reverse proxy, do not publish `/api/v1/setup/**`. Perform first-run setup through an SSH local port-forward directly to the application. Forwarded IP headers are not trusted for setup.

## Next
1. Pass CI compilation, Flyway migration, and PostgreSQL integration tests for menu administration.
2. Add order lifecycle transitions and kitchen workflow APIs.
3. Add tables/service state and audit events for Manager actions.
4. Add API contract and end-to-end tests for real frontend workflows.
