# Backend status

## Current milestone: first-run Manager setup and session security
- Added a staff-user model with server-owned MANAGER / STAFF roles.
- Added first-run setup status and initial Manager creation endpoints.
- Setup uses a PostgreSQL transaction-scoped advisory lock plus a singleton completion-marker constraint, so concurrent app instances cannot create multiple Managers. A durable singleton setup marker permanently prevents setup from being repeated even if the Manager row is later removed.
- Setup accepts loopback socket peers only; forwarded IP headers are disabled and not trusted.
- Passwords are BCrypt-hashed (work factor 12); raw passwords and hashes are never returned.
- Session-backed Spring Security form login and CSRF protection remain enabled.
- Public menu and customer order routes remain public. `/api/v1/staff/**` is Manager-only.

## Verification
The PostgreSQL integration tests use Testcontainers. Do not describe this feature as verified until the GitHub Actions Maven verification job passes.

## Known deployment constraint
When running behind a reverse proxy, the proxy must not publish `/api/v1/setup/**`. Perform first-run setup through an SSH local port-forward directly to the application. Forwarded headers are deliberately disabled for this purpose.

## Next
1. Confirm CI compilation, PostgreSQL migration, and integration tests.
2. Add authenticated staff-management endpoints.
3. Add protected menu management and order lifecycle endpoints.
4. Add kitchen, tables, team, and reporting APIs based on the actual frontend workflows.
