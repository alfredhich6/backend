# Backend status

## Current milestone: public API foundation committed
- Java 21 / Spring Boot 3.5 Maven application.
- PostgreSQL configuration and Flyway schema migration.
- System status endpoint and configurable CORS allowlist.
- Public menu category and item read endpoints.
- Customer order creation and public receipt lookup. Prices are calculated server-side from database menu records; client prices are not accepted.
- No sample menu, staff, sales, or order data is seeded.
- Staff and manager write operations are intentionally unavailable until authentication and role authorization are implemented.

## Verification
GitHub Actions runs Maven verification on pushes and pull requests. The workflow result must be checked before treating the code as verified.

## Next
1. Confirm CI compilation and tests.
2. Add staff authentication and role-based authorization.
3. Add protected menu management and order lifecycle endpoints.
4. Add kitchen, tables, team, and reporting APIs based on the real frontend workflows.
5. Connect frontend after backend deployment.