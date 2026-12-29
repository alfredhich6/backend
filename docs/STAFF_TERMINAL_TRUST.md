# Staff terminal trust — architecture decision

**Status:** Implementation in progress on `feature/trusted-staff-terminal`  
**Scope:** Backend authorization and session lifecycle, coordinated with the React staff workspace  
**Decision owner:** Café product owner

## Goal

A café workstation should reopen the staff workspace without asking for a username and password on every visit. This convenience must not turn staff APIs into public endpoints or weaken the existing server-side role, active-account, and CSRF controls.

The intended operating model is one Manager-authorized terminal assigned to one existing active staff account. The terminal acts as that assigned identity; it does not create a shared account or accept a role supplied by the browser.

## Existing baseline

The current backend uses Spring Security form login and a server session. Staff endpoints check the persisted staff account and role, including active status, on each request. Mutating requests use CSRF protection. The frontend stores no staff password by design, but currently presents a sign-in form. The one-time initial Manager setup is loopback-only.

These controls are the baseline and must remain in force.

## Proposed security model

1. An already authenticated active Manager authorizes the current workstation through a Manager-only endpoint.
2. The Manager selects an existing active STAFF or MANAGER account. The server validates the account and assigns its identity; the client cannot choose authorities or submit an arbitrary username as an authenticated identity.
3. The server creates a cryptographically random, high-entropy terminal credential. Only a one-way hash is persisted. The raw value is delivered once in a Secure (when HTTPS is used), HttpOnly, SameSite cookie with a narrow path and explicit expiry. Never place it in localStorage, sessionStorage, JavaScript-readable JSON, URLs, logs, or analytics.
4. Every request using terminal authentication resolves the credential server-side and checks that the terminal is not revoked/expired and its assigned account still exists, is active, and retains an allowed role. The authenticated principal is the assigned account, not a client-provided identity.
5. Managers can list authorized terminals (safe metadata only) and revoke one. Revocation must take effect on the next request, not merely at the next browser restart.
6. Deactivating the assigned staff account or changing it to a role that is not allowed must immediately invalidate terminal access.
7. Credential rotation, expiry, logout/clear-cookie behavior, and session invalidation must be explicit and tested. A lost or stolen workstation must be recoverable by revoking its terminal record from another Manager session.

## Important implementation constraints

- Do not add `permitAll()` to any `/api/v1/staff/**` route.
- Do not trust a username, role, terminal ID, or account ID asserted by the browser without checking it against persisted authorization state.
- Keep CSRF enabled for cookie-authenticated state-changing requests. Credentialed CORS must continue to use exact configured origins, never wildcard origins.
- Use cryptographically secure random bytes and a modern one-way hash (for example SHA-256 over a 256-bit random token); compare credential material safely and never persist the raw token.
- Store terminal label, assigned staff-user ID, token hash, created/last-used/expiry/revocation timestamps, and authorizing Manager ID. Do not expose hashes or credentials in API responses.
- Add database migrations for both SQLite and PostgreSQL if both configurations remain supported.
- Avoid an authentication-filter shortcut that accidentally lets an existing browser form-login session bypass terminal revocation. Define precedence and session behavior before coding. In particular, terminal authorization must be revocable independently of an old JSESSIONID.
- Do not silently fall back to a different staff identity when the terminal credential is invalid or revoked. Return 401 and require Manager re-authorization.
- Keep the initial Manager bootstrap route loopback-only and separate from terminal enrollment.
- Add rate limiting/abuse controls where any one-time enrollment code or credential exchange is introduced. Prefer Manager-authenticated enrollment over an unauthenticated self-approval code.
- Never store passwords, card credentials, or payment gateway credentials in terminal records.

## API contract to design and test

The implementation should settle exact routes and DTOs before coding. The intended operations are:

- Manager-authorized enrollment: assign a human-readable terminal label and existing staff account; set the HttpOnly cookie in the response.
- Manager-only terminal list: return ID, label, assigned username/role, active/revoked state, created/last-used/expiry timestamps; never return token hashes.
- Manager-only revocation: revoke one terminal immediately and clear the cookie when revoking the current terminal where applicable.
- Current-terminal status: report whether the current browser is authorized and which assigned staff identity it represents, without exposing credential material.
- Explicit terminal logout: revoke or clear according to the final product policy; do not imply that clearing a browser cookie revokes a copied credential unless the server record is also revoked.

## Required tests before merge

- Anonymous clients cannot enroll, list, revoke, or access staff endpoints.
- STAFF cannot enroll, list, or revoke terminals.
- Active MANAGER can enroll only an existing active account and cannot assign a disabled account.
- Browser-supplied role/username cannot override the server-side assigned identity.
- Token is random, never returned in JSON, never persisted raw, and cookie flags/expiry are correct for configured environment.
- A valid terminal reaches only endpoints allowed to its assigned role.
- Revocation blocks the very next request even if a browser session cookie remains.
- Account deactivation or disallowed role change blocks the very next request.
- Expiry and rotation work; old tokens stop working.
- CSRF remains required for mutations; CORS still requires configured origins.
- SQLite migration and integration tests pass; PostgreSQL migration/tests remain compatible if supported.
- Existing form login and one-time initial Manager setup continue to work as explicitly intended.

## Rollout

Implement backend persistence, enrollment/revocation services, authentication integration, and integration tests first. Then implement the Manager terminal UI and silent staff-workspace bootstrap in the frontend. Test local HTTP development separately from HTTPS production cookie behavior. Do not deploy or change a production server without explicit approval.

## Product decision

Use a named existing active STAFF or MANAGER account per terminal. This is the chosen model for auditability; do not introduce a shared anonymous identity. The first implementation uses a 30-day credential lifetime, Manager-authorized enrollment, Manager revocation, and server-side live account checks. Credential rotation is performed by revoking and re-enrolling the terminal; automatic rolling rotation is deferred.
