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

## Tables and operations
- [x] Persisted tables with seating capacity and AVAILABLE/OCCUPIED/RESERVED status.
- [x] Active dine-in order assignment, automatic OCCUPIED state, and safe release rules.
- [x] Staff dashboard aggregates for order totals, queue, status breakdown, and table occupancy.

## Café profile settings
- [x] Flyway V8 singleton café profile row with safe default branding.
- [x] Public profile read endpoint for customer-facing branding and contact details.
- [x] Manager-only profile read/update endpoints with field validation and CSRF.
- [x] PostgreSQL integration tests for public access, Manager authorization, persistence, and invalid input.

## Next operational work
- [ ] Back up production database before applying pending migrations, including V8.
- [ ] Deploy and verify profile endpoints and the frontend Settings workflow.
- [ ] Verify Tables workflow against deployed API, including V7 dine-in assignment.
- [ ] Add audit events for security-sensitive Manager actions.
- [ ] Add API contract and end-to-end tests for real frontend workflows.
- [ ] Add backup/restore, migration, session secret rotation, and production deployment documentation.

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


## Inventory valuation — moving weighted average (staged implementation)
- [x] Add effective-dated costing settings: method `MOVING_WEIGHTED_AVERAGE`, initial base currency EUR, and append-only valuation events/state (backend PR #46).
- [x] Maintain valuation per ingredient and stock location; use decimal-safe arithmetic and serialized ingredient-level stock writes (backend PR #46).
- [x] Add Manager-controlled opening valuation for existing on-hand quantities. Existing unpriced stock remains explicitly unvalued until evidenced opening value is entered (backend PR #46).
- [x] Integrate priced supplier receipts with moving-average updates and manual foreign-currency rates (backend PR #47).
- [x] Apply weighted-average rules to waste/issues, transfers, and physical counts (backend PR #48). Count gains without cost evidence remain unvalued and expose an OUT_OF_SYNC balance until a later verified count reconciles it.
- [x] Add controlled, effective-dated base-currency revaluation (backend PR #50). Manager-entered rate/date/source/reason; atomically convert synchronized valued balances; block if on-hand stock is unvalued or out of sync; preserve all historical receipt currencies and valuation snapshots.
- [x] Add Manager Inventory UI and audit/drill-down (frontend PR #67; CI passed). Do not claim tax-adjusted landed cost, recipe cost, COGS, margin or profit until the required source data/workflows exist.
- Policy: `docs/INVENTORY_MOVING_WEIGHTED_AVERAGE.md`. Historical receipts without prices remain unvalued; no automatic FX lookup or inferred costs.


## Remaining inventory costing work
- [x] Complete controlled, effective-dated base-currency revaluation (backend PR #50).
- [ ] Add evidenced valuation adjustments for previously unvalued stock/count gains where required.
- [ ] Only after recipe usage and stock valuation are complete, design cost allocation and COGS. Do not infer profit or margin.


## Evidence-backed count-gain valuation
- [x] Allow a Manager to attach documented cost evidence to additional stock found during a count, valuing only the unvalued quantity difference and preserving the existing moving average (backend PR #56).
- [ ] Add the corresponding Manager Inventory form and audit display.


## Recipe cost estimates by stock location
- [x] Add a Manager-only recipe cost estimate using the latest recipe version and current moving weighted average for a selected inventory location (backend PR #59).
- [x] Show total batch and per-menu-unit cost only when all recipe lines have synchronized valued stock; otherwise show missing-cost coverage without inventing a total.
- [ ] Keep this separate from actual sale consumption, COGS, margin and profit until order-to-stock location allocation is designed.


## Recipe ingredient source locations
- [x] Assign an active stock location to each ingredient line in new recipe versions, preserving old unassigned recipe versions (backend PR #61).
- [ ] Use each line's assigned location for theoretical recipe cost; retain an explicit fallback only for legacy recipes.
- [ ] Use the immutable recipe/location snapshot as the source for a future order-completion stock issue and actual COGS ledger.


## Actual sale consumption and COGS
- [x] At order completion, calculate required ingredient quantities from the immutable recipe snapshot and assigned source locations.
- [x] Preflight every ingredient/location and only post sale issues if all quantities and moving-average valuations are synchronized and sufficient.
- [x] Keep order completion independent from inventory readiness; mark incomplete costing as PENDING without partial stock deduction.
- [x] Persist order-level actual COGS amount/currency only after every sale issue and valuation event commits atomically.
- [x] Add Manager-only retry for recoverable pending costing after stock/valuation correction.
- [x] Add a Manager-only actual ingredient COGS report by date/currency with coverage and order-level drill-down.
- [ ] Add contribution margin only after revenue allocation, discounts/refunds/tax treatment and complete cost attribution are supported.


## Actual COGS reporting
- [x] Add Manager Finance reporting for posted recipe-based ingredient COGS, grouped by business date and currency, with pending/not-assessed coverage and order-level drill-down.
- [ ] Add contribution margin only after revenue allocation, discounts/refunds/tax treatment and complete cost attribution are supported.


## Inventory independence from Purchasing

- [x] Add a supplier-independent manual stock receipt API using ingredient, location, quantity and optional documented total value in the current base currency.
- [x] Reuse the stock movement ledger and moving weighted-average valuation; do not infer a cost when the receipt value is omitted.
- [x] Add integration tests for priced/unpriced manual receipts, weighted-average blending and idempotent retries.
- [ ] Merge the matching frontend workflow and verify both repositories' CI.
- [ ] Complete local Windows SQLite testing of Inventory alone before marking Inventory complete.
- [ ] After the optional Purchasing module is implemented, test supplier-linked receipts flowing into Inventory and test Purchasing's own workflows independently.


## Partial recipe costing and shortages
- [x] Issue each sold item's recipe independently when another item has no recipe snapshot.
- [x] Issue only available stock when a recipe requirement exceeds on-hand quantity; never create negative stock.
- [x] Record shortage quantities without creating negative stock; when a positive synchronized valued balance exists, include the shortage's estimated cost in partial order COGS using the pre-issue moving weighted-average cost, with an explicit estimate note. If no reliable positive-stock average exists, leave the shortage unvalued.
- [x] Keep physical stock movements accurate when available stock is unvalued; exclude unknown cost from COGS and expose valuation reconciliation.
- [x] Distinguish PARTIALLY_COSTED orders from fully POSTED, PENDING and NOT_ASSESSED in the API and Finance overview.
- [x] Pass backend CI and frontend CI (backend PR #68, run #52764259054; frontend PR #86, run #52764174217).
- [ ] Verify the scenarios against the local Windows SQLite database.
