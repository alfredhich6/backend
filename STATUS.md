# Backend status

## Current milestone: first-run Manager setup and session security
- Added a staff-user model with server-owned MANAGER / STAFF roles.
- Added first-run setup status and initial Manager creation endpoints.
- Setup uses a PostgreSQL transaction-scoped advisory lock plus a singleton completion-marker constraint, so concurrent app instances cannot create multiple Managers. A durable singleton setup marker permanently prevents setup from being repeated even if the Manager row is later removed.
- Setup accepts loopback socket peers only; forwarded IP headers are disabled and not trusted.
- Passwords are BCrypt-hashed (work factor 12); raw passwords and hashes are never returned.
- Session-backed Spring Security form login and CSRF protection remain enabled.
- Public menu and customer order routes remain public. `/api/v1/staff/**` is Manager-only.


## First-run Manager creation procedure
1. Install and start PostgreSQL, apply the Flyway migrations, and start the backend with its production database settings.
2. Keep the setup endpoint private. On the café computer, access the backend through loopback; for a remote server, create an SSH local port-forward to the backend and use that local forwarded address. Do not publish `/api/v1/setup/**` through the public reverse proxy.
3. Open the frontend's first-run setup page. It first calls `GET /api/v1/setup/status`; when `setupRequired` is true, it obtains a CSRF token from `GET /api/v1/security/csrf` and submits the Manager username and password to `POST /api/v1/setup/manager`.
4. The backend verifies the socket peer is loopback, validates the request and CSRF token, and atomically creates the sole Manager with a BCrypt password hash and server-assigned MANAGER role. The client cannot choose a role.
5. On success, the frontend directs the owner to the normal sign-in flow. The owner signs in using the new Manager credentials; the setup-status endpoint now reports `setupRequired: false`.
6. Any later setup attempt is rejected. If credentials are lost, use a separately authenticated account-recovery/administrative procedure; do not reopen public first-run setup or edit password hashes manually.

**Installer/operator requirements:** configure PostgreSQL connection settings, a strong unique database password, the backend port, allowed frontend origins, and a persistent session-cookie/HTTPS deployment configuration. Do not place Manager credentials in installer defaults, environment files committed to Git, logs, or support bundles. For remote first-run setup, the installer/operator documentation must explain SSH port-forwarding and ensure the public proxy blocks the setup route.

## Verification
The PostgreSQL integration tests use Testcontainers. Do not describe this feature as verified until the GitHub Actions Maven verification job passes.

## Known deployment constraint
When running behind a reverse proxy, the proxy must not publish `/api/v1/setup/**`. Perform first-run setup through an SSH local port-forward directly to the application. Forwarded headers are deliberately disabled for this purpose.

## Next
1. Confirm CI compilation, PostgreSQL migration, and integration tests.
2. Add authenticated staff-management endpoints.
3. Add protected menu management and order lifecycle endpoints.
4. Add kitchen, tables, team, and reporting APIs based on the actual frontend workflows.
