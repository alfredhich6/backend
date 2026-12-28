# AI Café Backend Roadmap

## Scope and guardrails
- Spring Boot / Java backend with PostgreSQL and Flyway migrations.
- The backend is the authority for authentication, roles, validation, and business rules.
- Never trust frontend role checks or forwarded client-IP headers for security decisions.
- Keep public customer routes separate from authenticated staff and Manager routes.
- Do not log passwords, password hashes, session identifiers, or setup secrets.

## Milestones

### Foundation and first-run setup
- [x] Establish Spring Boot API, PostgreSQL configuration, and Flyway schema.
- [x] Implement public menu reads and customer order submission/receipt lookup.
- [x] Add staff-user model with server-assigned roles and BCrypt password hashing.
- [x] Add setup-required status and atomic one-time initial Manager creation.
- [x] Restrict initial setup to loopback socket peers; ignore forwarded IP headers.
- [x] Add session authentication, CSRF protection, and Manager-only staff route boundary.
- [ ] Pass CI compilation, migration, and PostgreSQL integration/concurrency tests before calling setup verified.

### First-run Manager creation — owner and installer procedure
1. The installer provisions PostgreSQL and configures the backend's database URL, username, password, port, allowed frontend origins, and HTTPS/session settings. It must not create a default Manager or ship a default password.
2. Start the backend and database. Keep `/api/v1/setup/**` blocked at the public reverse proxy; the application itself accepts setup only from loopback socket peers.
3. On the café PC, open the frontend setup page against the local backend. For a remotely hosted backend, the owner first establishes an SSH local port-forward from the café PC to the backend's loopback-bound port, then opens the frontend using that local forwarded address. Do not expose the setup endpoint to the public internet.
4. The frontend reads `GET /api/v1/setup/status`. If setup is required, it fetches a CSRF token from `GET /api/v1/security/csrf` and submits the chosen Manager username and strong password to `POST /api/v1/setup/manager` with the session cookie and CSRF token.
5. The backend validates the loopback peer, CSRF token, username/password input, and setup state. A PostgreSQL transaction-scoped advisory lock plus the database's single-Manager constraint ensures simultaneous requests cannot create multiple initial Managers. The role is assigned as MANAGER on the server.
6. The owner signs in through the ordinary session login flow. Setup status then reports `setupRequired: false`; all repeat setup attempts are rejected. The installer must never reset this state automatically during upgrades or restarts.
7. If the owner loses access, use a separately authenticated recovery process. Do not reopen first-run setup, ship a recovery backdoor, or expose password hashes.

### Core management APIs
- [ ] Complete Manager-authenticated staff account creation, disablement, and role assignment.
- [ ] Add protected menu/category create, update, availability, and ordering operations.
- [ ] Add order lifecycle transitions and kitchen workflow endpoints.
- [ ] Add tables and service-state APIs.
- [ ] Add audit events for security-sensitive Manager actions.

### Reliability and release
- [ ] Add API contract and end-to-end tests for real frontend workflows.
- [ ] Add rate limits and operational monitoring where appropriate.
- [ ] Document backup/restore, migrations, session secret rotation, and production deployment.

## Security assumptions
- Setup security is based on the TCP socket peer address observed by the backend, not request headers. A reverse proxy must not expose setup routes; SSH local forwarding is the supported remote bootstrap path.
- Session cookies must be Secure in HTTPS deployments and appropriately SameSite; CSRF remains enabled for state-changing browser requests.
- Database migrations must preserve the permanent setup-completion marker and unique Manager invariant.
- Do not claim security verification until CI's PostgreSQL integration tests, including concurrent setup attempts, pass.
