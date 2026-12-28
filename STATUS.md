# Backend status

## Completed and merged
- Spring Boot API foundation, PostgreSQL configuration, and Flyway schema.
- Public menu reads and customer order submission/receipt lookup.
- One-time loopback-only first Manager setup, session authentication, CSRF, and BCrypt password hashing.
- Manager staff-account APIs: list, create, role change, activation/deactivation.
- Safe staff DTOs omit password hashes. Self-lockout and removal/demotion of the last active Manager are prevented.
- Staff API authorization re-checks live database role and active state on each request.

## In review: Manager menu management
- Manager-only category list/create/update with sort order and active state.
- Manager-only menu item list/create/update and availability controls.
- Case-insensitive unique category names enforced by a PostgreSQL functional unique index.
- Input validation covers names, descriptions, non-negative prices, and decimal precision.
- Items must belong to active categories. Public menu only returns active categories and available items.
- PostgreSQL integration tests cover role restrictions, category/item management, validation, uniqueness, and public-menu filtering.
- CI caught and fixed a Java test literal escaping issue and a lazy-loading error when mapping menu item responses. Await verification of the latest commit before marking complete.

## Deployment constraint
Keep `/api/v1/setup/**` blocked at public proxies. Initial setup must be performed from loopback or through an SSH local port-forward.

## Next
1. Pass latest PostgreSQL-backed CI for menu management and merge.
2. Implement order lifecycle transitions and kitchen workflow APIs.
3. Add tables/service state and audit events for Manager actions.
4. Add API contract and end-to-end tests for real frontend workflows.
