# AI Cafe API

Base path: `/api/v1`

## First-run setup
- `GET /setup/status` — returns only `{"setupRequired":true|false}`.
- `POST /setup/manager` — creates the initial Manager exactly once. Body: `{"username":"owner","password":"at-least-12-characters"}`. Username: 3–32 ASCII letters/digits/dot/underscore/hyphen. Password: 12–72 characters and at most 72 UTF-8 bytes.
- The create endpoint accepts only a loopback socket peer address. It does not trust `Forwarded` or `X-Forwarded-For`. If deployed behind a reverse proxy, do not expose this path through that proxy; perform setup through an SSH local port-forward directly to the application.
- Obtain a CSRF token from `GET /security/csrf` and send it in the returned header on the setup POST. Session-backed CSRF protection is enabled.
- A durable database setup marker makes completion permanent, even if the Manager account is later removed. The database enforces a single first-run completion marker; later authorized staff administration may add additional Manager accounts.
- Success returns `{"status":"created"}`; repeat setup returns HTTP 409. No password, hash, staff record, or role is returned.

## Session authentication
Spring Security form login uses the HTTP session. The default login endpoint is `POST /login` with form fields `username` and `password`. CSRF protection remains enabled for state-changing requests. The authenticated principal receives the role stored by the server.

## Existing public endpoints
- `GET /system/status`
- `GET /menu/categories`
- `GET /menu/items`
- `POST /orders`
- `GET /orders/{publicId}`

Public menu and customer order routes remain permitted. Requests under `/staff/**` require an active Manager account; the current database role and active flag are re-checked on each request so existing sessions lose access immediately after deactivation or demotion.

## Deployment
Use PostgreSQL. Flyway applies schema migrations; Hibernate validates the schema. Keep `DATABASE_URL`, `DATABASE_USERNAME`, and `DATABASE_PASSWORD` private. Set `CORS_ALLOWED_ORIGINS` to exact trusted browser origins. Do not enable forwarded headers unless the deployment has a deliberately configured trusted-proxy boundary.

## Windows installer configuration
- Install/use a Java 21 runtime.
- Provide `DATABASE_URL` as a JDBC PostgreSQL URL, plus `DATABASE_USERNAME` and `DATABASE_PASSWORD`. The installer must keep the password in the OS-protected application configuration, not in source files or logs.
- Optionally set `PORT` (defaults to 8080).
- Set `CORS_ALLOWED_ORIGINS` only to exact browser origins that genuinely need cross-origin access. Prefer serving the UI and API on the same origin so the session cookie and CSRF token work without cross-origin credentials.
- No setup-code secret is required. The initial Manager POST must reach the backend over a loopback connection (127.0.0.1 or ::1). If the installer uses a local reverse proxy, keep that proxy bound to the local machine and never publish the setup route externally.
- After installation, the UI should GET `/setup/status`, GET `/security/csrf`, then POST `/setup/manager` with the returned CSRF header. Do not write the submitted password to installer logs.


## Manager staff administration
All routes below require an authenticated session with the server-assigned MANAGER role and a valid CSRF token for state-changing requests.
- `GET /staff/users` — list staff account ID, username, role, active state, and creation time. Never returns password hashes.
- `POST /staff/users` — create an account. Body: `{"username":"barista","password":"at-least-12-characters","role":"STAFF"}`. The role must be MANAGER or STAFF; username uniqueness is case-insensitive.
- `PATCH /staff/users/{id}/active` — body `{"active":true|false}`; managers cannot deactivate their own account or deactivate the last active Manager.
- `PATCH /staff/users/{id}/role` — body `{"role":"MANAGER"|"STAFF"}`; the last active Manager cannot be demoted, and a Manager cannot demote their own account.
