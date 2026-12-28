# AI Cafe API

Base path: `/api/v1`

## First-run setup
- `GET /setup/status` — returns only `{"setupRequired":true|false}`.
- `POST /setup/manager` — creates the initial Manager exactly once. Body: `{"username":"owner","password":"at-least-12-characters"}`. Username: 3–32 ASCII letters/digits/dot/underscore/hyphen. Password: 12–72 characters and at most 72 UTF-8 bytes.
- The create endpoint accepts only a loopback socket peer address. It does not trust `Forwarded` or `X-Forwarded-For`. If deployed behind a reverse proxy, do not expose this path through that proxy; perform setup through an SSH local port-forward directly to the application.
- Obtain a CSRF token from `GET /security/csrf` and send it in the returned header on the setup POST. Session-backed CSRF protection is enabled.
- Success returns `{"status":"created"}`; repeat setup returns HTTP 409. No password, hash, staff record, or role is returned.

## Session authentication
Spring Security form login uses the HTTP session. The default login endpoint is `POST /login` with form fields `username` and `password`. CSRF protection remains enabled for state-changing requests. The authenticated principal receives the role stored by the server.

## Existing public endpoints
- `GET /system/status`
- `GET /menu/categories`
- `GET /menu/items`
- `POST /orders`
- `GET /orders/{publicId}`

Public menu and customer order routes remain permitted. Requests under `/staff/**` require the Manager role. No staff-management controller is exposed yet.

## Deployment
Use PostgreSQL. Flyway applies schema migrations; Hibernate validates the schema. Keep `DATABASE_URL`, `DATABASE_USERNAME`, and `DATABASE_PASSWORD` private. Set `CORS_ALLOWED_ORIGINS` to exact trusted browser origins. Do not enable forwarded headers unless the deployment has a deliberately configured trusted-proxy boundary.
