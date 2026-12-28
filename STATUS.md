# Backend status

## Current milestone: initial API foundation
- Spring Boot 3.5 / Java 21 project initialized.
- PostgreSQL environment configuration and Flyway schema migration.
- System health/status endpoint and strict CORS allowlist.
- No sample menu, staff, sales, or order data is seeded.
- Staff and manager operations remain unavailable until authentication and role authorization are implemented.

## Next
1. Add public menu read and customer order endpoints.
2. Verify compilation and tests in GitHub Actions.
3. Implement authenticated staff login and role-based authorization.
4. Add protected menu management and order lifecycle endpoints.
5. Connect frontend to the deployed API.