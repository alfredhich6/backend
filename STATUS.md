# Backend status

## Current milestone: Manager staff administration
- First-run setup creates the initial Manager exactly once, using a PostgreSQL transaction lock and durable setup marker; setup accepts loopback socket peers only.
- Session-backed Spring Security form login and CSRF protection remain enabled. Passwords are BCrypt-hashed; hashes are never returned.
- Manager-only staff APIs list accounts, create STAFF/MANAGER accounts, change roles, and activate/deactivate accounts.
- The API returns safe account DTOs without password hashes. Usernames are normalized and case-insensitive uniqueness is enforced by PostgreSQL.
- Self-deactivation, self-demotion, and removal/demotion of the last active Manager are rejected.
- Staff API authorization re-checks the current database active flag and role on every request, so an already-authenticated session does not retain Manager access after demotion or deactivation.
- Public menu and customer order routes remain public.

## Verification
- GitHub Actions Maven verification must pass against PostgreSQL before this milestone is considered verified.
- The first PR CI attempt failed at Java compilation because of escaped newline characters in SecurityConfig.java. That formatting issue has been corrected; the latest commit adds a regression test for immediate access revocation. Await the new CI run before calling this complete.

## Known deployment constraint
When running behind a reverse proxy, the proxy must not publish /api/v1/setup/**. Perform first-run setup through an SSH local port-forward directly to the application. Forwarded IP headers are deliberately not trusted for setup.

## Next
1. Pass CI compilation, Flyway migration, and PostgreSQL integration tests for staff administration.
2. Add Manager-protected menu category and item management APIs.
3. Add order lifecycle transitions and kitchen workflow APIs.
4. Add tables/service state, audit events, and API contract tests for the real frontend workflows.
