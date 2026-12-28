# AI Café Backend Roadmap

## Guardrails
- Spring Boot and PostgreSQL are authoritative for authentication, roles, validation, and business rules.
- Keep public customer routes separate from authenticated staff and Manager routes.
- Never trust forwarded client-IP headers for initial setup unless a trusted proxy boundary is explicitly configured.
- Never log passwords, password hashes, session identifiers, or setup secrets.

## Foundation and first-run setup
- [x] Spring Boot API, PostgreSQL configuration, and Flyway schema.
- [x] Public menu reads and customer order submission/receipt lookup.
- [x] Staff-user model, server-assigned roles, BCrypt password hashing.
- [x] Atomic one-time initial Manager setup, loopback-only, session authentication and CSRF.
- [x] CI compilation and PostgreSQL integration verification.

## Manager staff administration
- [x] Manager-only staff listing, creation, role assignment, activation/deactivation.
- [x] Response DTOs omit password hashes.
- [x] Prevent self-deactivation/self-demotion and removal/demotion of the last active Manager.
- [x] Re-check active state and role against PostgreSQL on each staff API request.
- [x] PostgreSQL integration tests pass in CI.

## Manager menu administration
- [x] Manager-only category listing, creation, editing, sort order, and activation/deactivation.
- [x] Manager-only menu item listing, creation, editing, and availability controls.
- [x] Validate price precision, required fields, text lengths, and active category assignment.
- [x] Public menu filters out unavailable items and inactive categories.
- [x] PostgreSQL-backed CI and integration tests passed before merge.

## Staff order and kitchen workflow
- [x] Staff/Manager order queue with status filtering and oldest-first ordering.
- [x] Enforce valid order transitions and cancellation rules on the server.
- [x] Keep public order lookup read-only and customer totals server-calculated.
- [x] PostgreSQL integration tests for authorization, status transitions, and queue output.

## Frontend integration support
- [x] Credentialed CORS for the configured exact frontend origin.
- [x] Spring Security CORS processing enabled.
- [x] Allow the CSRF request header for browser writes.

## Next workflows
- [ ] Tables and service-state APIs.
- [ ] Audit events for security-sensitive Manager actions.
- [ ] API contract and end-to-end tests for real frontend workflows.
- [ ] Backup/restore, migration, session secret rotation, and production deployment documentation.

## First-run Manager procedure
1. Installer provisions PostgreSQL and configures JDBC URL, database username/password, backend port, allowed frontend origins, and HTTPS/session settings. No default Manager credentials are shipped.
2. Keep `/api/v1/setup/**` blocked at the public reverse proxy. The backend accepts initial setup only from loopback socket peers.
3. On the café PC, open the frontend setup page against the local backend. For a remote server, use an SSH local port-forward to the backend's loopback-bound port.
4. Frontend reads `GET /api/v1/setup/status`, obtains a CSRF token from `GET /api/v1/security/csrf`, and submits the owner's chosen username/password to `POST /api/v1/setup/manager`.
5. Backend validates the socket peer, CSRF token, input, and setup state; PostgreSQL transaction locking and database constraints prevent concurrent initial Managers.
6. Owner signs in through normal session login. Setup status becomes false permanently; upgrades/restarts must not reset the setup marker.
7. For lost credentials, use a separately authenticated recovery process; never reopen initial setup or ship a recovery backdoor.

## Security assumptions
- Setup security uses the backend-observed socket peer, not request headers. Reverse proxies must not expose setup routes.
- Browser state-changing requests require CSRF; session cookies must be Secure over HTTPS and SameSite-appropriate.
- The database setup marker and unique username index must be retained by migrations.
